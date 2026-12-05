package com.studymind.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class GeminiAIServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void buildRequestPayloadEscapesQuotesControlCharsAndUnicode() throws Exception {
        GeminiAIService service = new GeminiAIService(objectMapper);
        String prompt = "Line1\nLine2\t\"quoted\"\\slash and π";

        String json = service.buildRequestPayload(prompt);
        JsonNode parsed = objectMapper.readTree(json);

        assertEquals(prompt, parsed.path("contents").path(0).path("parts").path(0).path("text").asText());
    }

    @Test
    void extractTextFromResponseHandlesCompactJsonIgnoresThoughtPartsAndCapsLength() {
        GeminiAIService service = new GeminiAIService(objectMapper);

        String compactMultiPart = """
                {"candidates":[{"content":{"parts":[{"text":"internal reasoning","thought":true},{"text":"Hello "},{"text":"World\\nLine2"}]}}]}
                """;
        assertEquals("Hello World\nLine2", service.extractTextFromResponse(compactMultiPart));

        String longText = "A".repeat(17_000);
        String longPayload = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + longText + "\"}]}}]}";
        assertEquals(16_000, service.extractTextFromResponse(longPayload).length());
    }

    @Test
    void allowedModelsIncludesUiDefaultAndHandlesMissingKey() {
        GeminiAIService service = new GeminiAIService(objectMapper);
        ReflectionTestUtils.setField(service, "apiKey", "");
        ReflectionTestUtils.setField(service, "model", "gemini-3.5-flash-lite");

        String reply = service.generateResponseWithModel("Explain 3NF", "gemini-3.8-flash");
        assertTrue(reply.contains("GEMINI_API_KEY"));
    }
}
