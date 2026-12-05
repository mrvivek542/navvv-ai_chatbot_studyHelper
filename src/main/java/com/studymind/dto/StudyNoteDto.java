package com.studymind.dto;

import java.time.LocalDateTime;

/**
 * DTO representing a persisted StudyNote (summary or YouTube lecture notes).
 */
public record StudyNoteDto(
        Long id,
        Long documentId,
        String documentName,
        String sourceType,
        String sourceReference,
        String title,
        String content,
        LocalDateTime createdAt
) {
}
