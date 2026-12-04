package com.studymind.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Validated request payload for saving a custom or edited study note.
 */
public class SaveNoteRequest {

    @NotBlank(message = "Note title is required.")
    @Size(max = 160, message = "Note title must not exceed 160 characters.")
    private String title;

    @NotBlank(message = "Note content cannot be empty.")
    @Size(max = 50000, message = "Note content is too long.")
    private String content;

    private Long documentId;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Long getDocumentId() {
        return documentId;
    }

    public void setDocumentId(Long documentId) {
        this.documentId = documentId;
    }
}
