package com.studymind.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Data Transfer Object (DTO) for handling chat requests with validation constraints.
 */
public class ChatRequest {

    @NotBlank(message = "Message cannot be empty.")
    @Size(max = 4000, message = "Message must not exceed 4,000 characters.")
    private String message;

    private Long conversationId;

    @Pattern(regexp = "^[a-zA-Z0-9_.-]{0,50}$", message = "Invalid model identifier.")
    private String model;

    public ChatRequest() {
    }

    public ChatRequest(String message) {
        this.message = message;
    }

    public ChatRequest(String message, Long conversationId) {
        this.message = message;
        this.conversationId = conversationId;
    }

    public ChatRequest(String message, Long conversationId, String model) {
        this.message = message;
        this.conversationId = conversationId;
        this.model = model;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public Long getConversationId() {
        return conversationId;
    }

    public void setConversationId(Long conversationId) {
        this.conversationId = conversationId;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }
}
