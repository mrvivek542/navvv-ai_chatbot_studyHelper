package com.studymind.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * DTO representing a persisted Quiz header and optional list of questions.
 */
public record QuizDto(
        Long id,
        Long documentId,
        String documentName,
        String title,
        int questionCount,
        LocalDateTime createdAt,
        List<QuizQuestionDto> questions
) {
}
