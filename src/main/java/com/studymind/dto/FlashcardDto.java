package com.studymind.dto;

import java.time.LocalDateTime;

/**
 * DTO representing a persisted active-recall Flashcard.
 */
public record FlashcardDto(
        Long id,
        Long documentId,
        String documentName,
        String deckTitle,
        int cardOrder,
        String frontText,
        String backText,
        LocalDateTime createdAt
) {
}
