package com.tcmseek.ai.research;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.tcmseek.ai.research.ResearchModels.*;

final class ResearchProgress {

    private static final Set<String> REMOTE_STATES = Set.of(
            "queued", "in_progress", "waiting_approval", "completed", "cancelled", "failed", "incomplete");
    private final Run initial;
    private final List<Activity> activity;
    private final List<Artifact> artifacts;
    private final StringBuilder reply;
    private String state;
    private String error;
    private TokenUsage usage;
    private Long durationMs;
    private long cursor;

    ResearchProgress(Job job) {
        initial = job.run();
        state = initial.state();
        error = initial.error();
        usage = initial.usage();
        durationMs = initial.durationMs();
        reply = new StringBuilder(initial.reply());
        activity = new ArrayList<>(initial.activity());
        artifacts = new ArrayList<>(initial.artifacts());
        cursor = job.cursor();
    }

    void accept(ComAiClient.Event event) {
        cursor = event.id();
        JsonNode data = event.data();
        String type = event.type();
        if (type.equals("run.started")) {
            state = "in_progress";
        } else if (type.startsWith("run.")) {
            String eventState = type.substring("run.".length());
            if (REMOTE_STATES.contains(eventState)) {
                state = eventState;
            }
            if (data.has("state") || data.has("output")) {
                acceptRun(data);
            } else if (state.equals("failed") || state.equals("incomplete")) {
                error = remoteError(data.path("error"));
            }
        } else if (type.endsWith(".delta") && (type.contains("text") || type.contains("message"))) {
            JsonNode delta = data.path("delta");
            reply.append(delta.isTextual() ? delta.textValue() : firstText(data, "text", "delta", "content"));
        } else if (type.startsWith("artifact")) {
            addArtifact(data.has("artifact") ? data.get("artifact") : data);
        } else if (type.startsWith("analysis.plan") || type.startsWith("tool.") || type.startsWith("workflow.")) {
            var update = new Activity(type, firstText(data, "label", "title", "tool_name", "name", "step"),
                    firstText(data, "stage", "status", "state"));
            if (activity.isEmpty() || !activity.get(activity.size() - 1).equals(update)) {
                if (activity.size() == 30) {
                    activity.remove(0);
                }
                activity.add(update);
            }
        }
    }

    void acceptRun(JsonNode data) {
        String remoteState = data.path("state").asText("");
        if (REMOTE_STATES.contains(remoteState)) {
            state = remoteState;
        }
        JsonNode output = data.path("output");
        JsonNode remoteUsage = output.path("usage");
        Long inputTokens = nonNegativeLong(remoteUsage.path("input"));
        Long outputTokens = nonNegativeLong(remoteUsage.path("output"));
        if (inputTokens != null || outputTokens != null) {
            usage = new TokenUsage(inputTokens, outputTokens);
        }
        if (isTerminal(state)) {
            Long createdAt = nonNegativeLong(data.path("created_at"));
            Long updatedAt = nonNegativeLong(data.path("updated_at"));
            if (createdAt != null && updatedAt != null && updatedAt >= createdAt) {
                durationMs = updatedAt - createdAt;
            }
        }
        String text = firstText(output, "text", "output_text", "reply", "answer", "content", "message", "response");
        if (!text.isBlank() && (isTerminal(state) || (reply.isEmpty() && cursor == 0))) {
            reply.setLength(0);
            reply.append(text);
        }
        output.path("artifacts").forEach(this::addArtifact);
        output.path("files").forEach(this::addArtifact);
        if (state.equals("failed") || state.equals("incomplete")) {
            error = remoteError(data.path("error"));
        }
    }

    private void addArtifact(JsonNode data) {
        if (!data.isObject()) {
            return;
        }
        String fileId = firstText(data, "file_id", "fileId", "id");
        String name = firstText(data, "name", "filename", "title");
        if (!fileId.isBlank() && !name.isBlank()
                && artifacts.stream().noneMatch(entry -> entry.fileId().equals(fileId))) {
            artifacts.add(new Artifact(fileId, name));
        }
    }

    private Long nonNegativeLong(JsonNode value) {
        return value.isIntegralNumber() && value.canConvertToLong() && value.longValue() >= 0
                ? value.longValue() : null;
    }

    private String firstText(JsonNode data, String... names) {
        if (data.isTextual()) {
            return data.textValue();
        }
        if (data.isArray()) {
            StringBuilder result = new StringBuilder();
            for (JsonNode part : data) {
                result.append(firstText(part, names));
            }
            return result.toString();
        }
        for (String name : names) {
            JsonNode child = data.path(name);
            if (child.isTextual() || child.isArray() || child.isObject()) {
                String value = firstText(child, names);
                if (!value.isBlank()) {
                    return value;
                }
            }
        }
        return "";
    }

    private String remoteError(JsonNode data) {
        String code = data.path("code").asText("");
        if (code.toLowerCase(Locale.ROOT).matches("[a-z0-9_]{1,100}")) {
            return code;
        }
        return state.equals("incomplete") ? "agent_incomplete" : "agent_execution_failed";
    }

    void fail(String error) {
        state = "failed";
        this.error = error;
    }

    long cursor() {
        return cursor;
    }

    boolean terminal() {
        return isTerminal(state);
    }

    Run snapshot() {
        return new Run(initial.id(), initial.conversationId(), state, reply.toString(),
                List.copyOf(activity), List.copyOf(artifacts), error, initial.createdAt(), initial.updatedAt(),
                usage, durationMs);
    }
}
