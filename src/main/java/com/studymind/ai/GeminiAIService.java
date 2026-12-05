package com.studymind.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * GeminiAIService implements AIService using pure Java standard library (java.net.http.HttpClient)
 * with hardened API key handling, Jackson JSON serialization/parsing, and model whitelisting.
 */
@Service
public class GeminiAIService implements AIService {

    private static final Logger logger = LoggerFactory.getLogger(GeminiAIService.class);
    private static final int MAX_RESPONSE_CHARS = 16000;

    private static final Set<String> ALLOWED_MODELS = Set.of(
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash",
            "gemini-1.5-flash",
            "gemini-1.5-pro",
            "gemini-2.0-flash",
            "gemini-2.5-flash"
    );

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    @Value("${gemini.api.key:${GEMINI_API_KEY:}}")
    private String apiKey;

    @Value("${gemini.model:gemini-3.5-flash-lite}")
    private String model;

    public GeminiAIService() {
        this(new ObjectMapper());
    }

    @Autowired
    public GeminiAIService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    @Override
    public String generateResponse(String prompt) {
        return generateResponseWithModel(prompt, this.model);
    }

    @Override
    public String generateResponseWithModel(String prompt, String modelName) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            logger.warn("Gemini API key is not configured.");
            return "Notice: Gemini API Key is not set. Please set the GEMINI_API_KEY environment variable to chat with the live AI model.";
        }

        if (prompt == null || prompt.trim().isEmpty()) {
            return "Please enter a valid message.";
        }

        // Validate and sanitize requested model name against whitelist
        String chosenModel = (modelName != null && ALLOWED_MODELS.contains(modelName.trim())) 
                ? modelName.trim() 
                : this.model;

        try {
            // Secure API key transport: Header based (never in URL query params)
            String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                    + chosenModel + ":generateContent";

            String requestBody = buildRequestPayload(prompt);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey.trim())
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                return extractTextFromResponse(response.body());
            } else {
                logger.error("Gemini API responded with status: {}", response.statusCode());
                if (response.statusCode() == 400) {
                    return "AI Request Error: Invalid request or unsupported prompt structure.";
                } else if (response.statusCode() == 403 || response.statusCode() == 401) {
                    return "AI Authentication Error: The provided Gemini API Key is invalid or expired.";
                } else if (response.statusCode() == 429) {
                    return "AI Rate Limit: The free-tier quota is temporarily exhausted. Please retry in a few seconds.";
                }
                return "AI Service temporarily unavailable (Status code: " + response.statusCode() + ").";
            }

        } catch (IOException | InterruptedException e) {
            logger.error("Network error communicating with Gemini API", e);
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return "Network Error: Could not connect to AI service. Please check your internet connection.";
        } catch (Exception e) {
            logger.error("Unexpected error in GeminiAIService", e);
            return "Internal Error: Unable to process response right now.";
        }
    }

    String buildRequestPayload(String prompt) throws Exception {
        Map<String, Object> payload = Map.of(
                "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt))))
        );
        return objectMapper.writeValueAsString(payload);
    }

    /**
     * Extracts response text from Gemini's JSON payload using Jackson ObjectMapper
     * and caps output length to prevent excessive memory usage.
     */
    String extractTextFromResponse(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode parts = root.path("candidates").path(0).path("content").path("parts");
            if (!parts.isArray() || parts.isEmpty()) {
                return "I received an answer, but could not parse the response text.";
            }

            StringBuilder sb = new StringBuilder();
            for (JsonNode part : parts) {
                if (part.hasNonNull("text") && !part.path("thought").asBoolean(false)) {
                    sb.append(part.get("text").asText());
                }
            }
            if (sb.isEmpty()) {
                return "I received an answer, but could not parse the response text.";
            }
            String text = sb.toString().trim();
            return text.length() > MAX_RESPONSE_CHARS ? text.substring(0, MAX_RESPONSE_CHARS) : text;
        } catch (Exception e) {
            logger.warn("Failed to parse Gemini JSON output cleanly: {}", e.getMessage());
            return "Successfully received response, but encountered a formatting issue.";
        }
    }
}
