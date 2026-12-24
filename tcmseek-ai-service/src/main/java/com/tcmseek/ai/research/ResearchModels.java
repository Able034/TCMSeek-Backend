package com.tcmseek.ai.research;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class ResearchModels {

    static final int MAX_AGENT_ALIAS_LENGTH = 100;
    static final int MAX_FILE_BYTES = 20 * 1024 * 1024;
    static final int MAX_FILES_PER_TURN = 8;
    static final long MAX_TOTAL_FILE_BYTES = 80L * 1024 * 1024;
    static final int MAX_FILE_BASE64 = ((MAX_FILE_BYTES + 2) / 3) * 4;

    private ResearchModels() {}

    record Agent(String id, String name) {}

    record SubmitRequest(@NotNull UUID conversationId, @NotNull UUID requestId,
                         @NotBlank @Size(max = MAX_AGENT_ALIAS_LENGTH) String agent,
                         @NotBlank @Size(max = 60000) String input,
                         @Size(max = MAX_FILES_PER_TURN) List<@NotNull @Valid FileInput> files) {}

    record FileInput(@NotBlank @Size(max = 128) String name,
                     @NotNull @Size(max = MAX_FILE_BASE64) String contentBase64) {}

    record Upload(String name, byte[] content) {}

    record Conversation(UUID id, String agent, String title, Instant updatedAt) {}

    record ConversationPage(List<Conversation> items, boolean hasMore) {}

    record History(Conversation conversation, List<Turn> turns, boolean hasMore) {}

    record Turn(String input, Instant createdAt, List<Attachment> attachments, Run run) {}

    record Attachment(int position, String name, int sizeBytes) {}

    record PendingAttachment(int position, String name, String remoteId, byte[] content) {}

    record Activity(String type, String label, String stage) {}

    record Artifact(String fileId, String name) {}

    record TokenUsage(Long input, Long output) {}

    record Run(UUID id, UUID conversationId, String state, String reply, List<Activity> activity,
               // Only the artifact name and its position are returned by the controller.
               List<Artifact> artifacts, String error, Instant createdAt, Instant updatedAt,
               TokenUsage usage, Long durationMs) {}

    record Job(Run run, UUID leaseId, String remoteRunId, String remoteConversationId,
               String agent, String input, long cursor, int failureCount) {}

    static boolean isTerminal(String state) {
        return switch (state) {
            case "completed", "cancelled", "failed", "incomplete" -> true;
            default -> false;
        };
    }
}
