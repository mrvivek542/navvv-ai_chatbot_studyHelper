package com.studymind.dto;

import java.time.LocalDateTime;

/**
 * DTO exposing persisted StudyDocument metadata (never internal disk paths).
 */
public record StudyDocumentDto(
        Long id,
        String fileName,
        String fileType,
        String contentType,
        long fileSizeBytes,
        int pageCount,
        int wordCount,
        LocalDateTime createdAt,
        boolean fileAvailable
) {
}
