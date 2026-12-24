package com.tcmseek.ai.service;

import com.tcmseek.ai.dto.AiMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.tcmseek.ai.service.TcmReasonChatService.recentContext;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TcmReasonContextTest {
    private static AiMessage message(String role, String text) {
        AiMessage message = new AiMessage();
        message.setRole(role);
        message.setContent(text);
        return message;
    }

    @Test
    void dropsExcessMemoryWithoutSplittingTheNewestTurn() {
        var history = List.of(message("system", "m".repeat(200)), message("user", "first"),
                message("assistant", "answer"), message("user", "question"));
        assertEquals(history, recentContext(history, "prompt", 0));
        assertEquals(history.subList(1, 4), recentContext(history, "prompt", 55));
        assertEquals(history.subList(3, 4), recentContext(history, "prompt", 40));
        assertEquals(history.subList(3, 4), recentContext(history, "prompt", 1));
    }
}
