package com.tcmseek.ai.research;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static com.tcmseek.ai.research.ResearchModels.Agent;
import static com.tcmseek.ai.research.ResearchModels.MAX_AGENT_ALIAS_LENGTH;

@Component
class ComAiClient {

    private final ObjectMapper json;
    private final String baseUrl;
    private final String key;

    ComAiClient(ObjectMapper json,
                @Value("${tcmseek.ai.research.base-url:https://comainexus.com/api/agent/v1}") String baseUrl,
                @Value("${tcmseek.ai.research.api-key:}") String key) {
        this.json = json;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.key = key.trim();
    }

    boolean configured() {
        return !key.isEmpty();
    }

    List<Agent> listAgents() throws IOException {
        JsonNode data = request("/agents", null, null).path("data");
        if (!data.isArray()) {
            throw new IOException("ComAI agent catalog is missing its data array");
        }
        Map<String, Agent> agents = new LinkedHashMap<>();
        for (JsonNode item : data) {
            String alias = item.path("model").asText("");
            if (!alias.isBlank() && alias.length() <= MAX_AGENT_ALIAS_LENGTH) {
                String name = item.path("name").asText("");
                agents.putIfAbsent(alias, new Agent(alias, name.isBlank() ? alias : name));
            }
        }
        return List.copyOf(agents.values());
    }

    String createConversation(String agent) throws IOException {
        return requiredId(request("/conversations", Map.of("agent", agent), null));
    }

    String upload(String name, byte[] content) throws IOException {
        return requiredId(request("/files", Map.of(
                "name", name, "content_base64", Base64.getEncoder().encodeToString(content)), null));
    }

    JsonNode createRun(UUID runId, String agent, String conversationId, String input, List<String> files)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("agent", agent);
        body.put("conversation_id", conversationId);
        body.put("input", input);
        if (!files.isEmpty()) {
            body.put("file_ids", files);
        }
        return request("/runs", body, runId);
    }

    JsonNode getRun(String id) throws IOException {
        return request("/runs/" + pathSegment(id), null, null);
    }

    byte[] download(String id) throws IOException {
        HttpURLConnection connection = connect("/files/" + pathSegment(id), "application/octet-stream");
        try (InputStream input = checkedBody(connection)) {
            return input.readAllBytes();
        } finally {
            connection.disconnect();
        }
    }

    void readEvents(String id, long after, Predicate<Event> consumer) throws IOException {
        HttpURLConnection connection = connect("/runs/" + pathSegment(id) + "/events?after=" + after,
                "text/event-stream");
        connection.setReadTimeout(5000);
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                checkedBody(connection), StandardCharsets.UTF_8))) {
            String eventName = "";
            long eventId = 0;
            StringBuilder data = new StringBuilder();
            String line;
            while (System.nanoTime() < deadline && (line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    if (eventId > after && !data.isEmpty()) {
                        JsonNode envelope = json.readTree(data.toString());
                        String type = envelope.path("type").asText(eventName);
                        JsonNode payload = envelope.has("data") ? envelope.get("data") : envelope;
                        if (!consumer.test(new Event(eventId, type, payload))) {
                            return;
                        }
                        after = eventId;
                    }
                    eventName = "";
                    eventId = 0;
                    data.setLength(0);
                } else if (line.startsWith("id:")) {
                    eventId = Long.parseLong(line.substring(3).trim());
                } else if (line.startsWith("event:")) {
                    eventName = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    data.append(line.substring(5).stripLeading()).append('\n');
                }
            }
        } finally {
            connection.disconnect();
        }
    }

    static String requiredId(JsonNode response) throws IOException {
        String id = response.path("id").asText("");
        if (id.isBlank()) {
            throw new IOException("ComAI response omitted its id");
        }
        return id;
    }

    private JsonNode request(String path, Object body, UUID idempotencyKey) throws IOException {
        HttpURLConnection connection = connect(path, "application/json");
        try {
            if (body != null) {
                byte[] payload = json.writeValueAsBytes(body);
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setFixedLengthStreamingMode(payload.length);
                if (idempotencyKey != null) {
                    connection.setRequestProperty("Idempotency-Key", idempotencyKey.toString());
                }
                try (var output = connection.getOutputStream()) {
                    output.write(payload);
                }
            }
            try (InputStream input = checkedBody(connection)) {
                return json.readTree(input);
            }
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection connect(String path, String accept) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(baseUrl + path).toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(10000);
        connection.setRequestProperty("Authorization", "Bearer " + key);
        connection.setRequestProperty("Accept", accept);
        return connection;
    }

    private InputStream checkedBody(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) {
            throw new RemoteException(status);
        }
        return connection.getInputStream();
    }

    private String pathSegment(String value) {
        return UriUtils.encodePathSegment(value, StandardCharsets.UTF_8);
    }

    record Event(long id, String type, JsonNode data) {}

    static final class RemoteException extends IOException {
        private final int status;

        RemoteException(int status) {
            super("ComAI returned HTTP " + status);
            this.status = status;
        }

        boolean canRetry() {
            return status == 408 || status == 429 || status >= 500;
        }
    }
}
