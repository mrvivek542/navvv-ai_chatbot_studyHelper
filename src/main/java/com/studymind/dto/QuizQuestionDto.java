package com.studymind.dto;

/**
 * DTO for a single multiple-choice question inside a Quiz.
 */
public record QuizQuestionDto(
        Long id,
        int questionOrder,
        String questionText,
        String optionA,
        String optionB,
        String optionC,
        String optionD,
        String correctOption,
        String explanation
) {
}
