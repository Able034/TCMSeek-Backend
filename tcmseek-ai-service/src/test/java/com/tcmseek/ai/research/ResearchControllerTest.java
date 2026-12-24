package com.tcmseek.ai.research;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

import static com.tcmseek.ai.research.ResearchModels.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResearchControllerTest {
    private final ResearchRepository db = mock(ResearchRepository.class);
    private final ComAiClient client = mock(ComAiClient.class);
    private final ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
    private final ResearchController api = new ResearchController(db, client, executor, new ObjectMapper());

    @Test
    void missingIdentityStopsBeforeAnyLookup() {
        for (String owner : new String[]{null, "", "anonymous", "a".repeat(65)}) {
            assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                    () -> api.events(owner, UUID.randomUUID())).getStatusCode());
        }
        verifyNoInteractions(db, client, executor);
    }

    @Test
    void upstreamTimeoutReturnsBadGateway() throws Exception {
        when(client.configured()).thenReturn(true);
        when(client.listAgents()).thenThrow(new SocketTimeoutException());
        assertEquals(HttpStatus.BAD_GATEWAY, assertThrows(ResponseStatusException.class,
                () -> api.agents("user")).getStatusCode());
    }

    @Test
    void decodedAttachmentCannotExceedTwentyMiB() throws Exception {
        when(client.configured()).thenReturn(true);
        when(client.listAgents()).thenReturn(List.of(new Agent("demo", "Demo")));
        String encoded = Base64.getEncoder().encodeToString(new byte[MAX_FILE_BYTES + 1]);
        SubmitRequest request = new SubmitRequest(UUID.randomUUID(), UUID.randomUUID(), "demo",
                "test", List.of(new FileInput("test.txt", encoded)));
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, assertThrows(ResponseStatusException.class,
                () -> api.submit("user", request)).getStatusCode());
        verifyNoInteractions(db);
    }

    @Test
    void attachmentAtTwentyMiBIsAccepted() throws Exception {
        when(client.configured()).thenReturn(true);
        when(client.listAgents()).thenReturn(List.of(new Agent("demo", "Demo")));
        UUID conversationId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        Instant now = Instant.now();
        Run run = new Run(UUID.randomUUID(), conversationId, "queued", "", List.of(), List.of(),
                null, now, now, null, 0L);
        Turn turn = new Turn("test", now, List.of(new Attachment(0, "test.bin", MAX_FILE_BYTES)), run);
        when(db.submit(eq("user"), any(), anyList(), anyString())).thenReturn(turn);
        String encoded = Base64.getEncoder().encodeToString(new byte[MAX_FILE_BYTES]);
        SubmitRequest request = new SubmitRequest(conversationId, requestId, "demo", "test",
                List.of(new FileInput("test.bin", encoded)));
        assertEquals("queued", api.submit("user", request).getBody().run().state());
    }

    @Test
    void failedRunIsTerminalAndDoesNotSchedulePolling() throws Exception {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        Run failed = new Run(id, UUID.randomUUID(), "failed", "", List.of(), List.of(),
                "agent_request_failed", now, now, null, 1200L);
        when(db.getRun("user", id)).thenReturn(failed);
        assertEquals("failed", api.run("user", id).state());
        assertEquals("agent_request_failed", api.run("user", id).error());
        var stream = api.events("user", id);
        assertEquals("no", stream.getHeaders().getFirst("X-Accel-Buffering"));
        assertNotNull(stream.getBody());
        assertEquals(45000L, stream.getBody().getTimeout().longValue());
        verifyNoInteractions(executor);
    }
}
