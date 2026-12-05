package com.studymind.controller;

import com.studymind.dto.*;
import com.studymind.model.User;
import com.studymind.security.UserSessionResolver;
import com.studymind.service.StudyLibraryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * StudyLibraryApiController provides endpoints to list, open, activate, save,
 * and delete persisted study documents, notes/summaries, quizzes, and flashcards.
 */
@RestController
@RequestMapping("/api/library")
public class StudyLibraryApiController {

    private static final Logger logger = LoggerFactory.getLogger(StudyLibraryApiController.class);

    private final StudyLibraryService studyLibraryService;
    private final UserSessionResolver sessionResolver;

    public StudyLibraryApiController(StudyLibraryService studyLibraryService,
                                     UserSessionResolver sessionResolver) {
        this.studyLibraryService = studyLibraryService;
        this.sessionResolver = sessionResolver;
    }

    // ==================== DOCUMENTS ====================

    @GetMapping("/documents")
    public ResponseEntity<List<StudyDocumentDto>> listDocuments(HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        return ResponseEntity.ok(studyLibraryService.listDocuments(user, ownerId));
    }

    @GetMapping("/documents/{id}")
    public ResponseEntity<?> getDocument(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        return studyLibraryService.getDocument(id, user, ownerId)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> notFound("Document not found."));
    }

    @PostMapping("/documents/{id}/activate")
    public ResponseEntity<?> activateDocument(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        try {
            Optional<StudyDocumentDto> activated = studyLibraryService.activateDocument(id, user, ownerId);
            if (activated.isEmpty()) {
                return notFound("Document not found.");
            }
            return ResponseEntity.ok(Map.of("success", true, "document", activated.get()));
        } catch (Exception ex) {
            logger.error("Could not activate document id={}: {}", id, ex.getMessage());
            return ResponseEntity.internalServerError().body(Map.of(
                    "success", false,
                    "error", "Could not load document from storage."
            ));
        }
    }

    @GetMapping("/documents/{id}/download")
    public ResponseEntity<?> downloadDocument(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        Optional<StudyDocumentDto> metaOpt = studyLibraryService.getDocument(id, user, ownerId);
        if (metaOpt.isEmpty()) {
            return notFound("Document not found.");
        }
        try {
            Optional<byte[]> bytesOpt = studyLibraryService.loadDocumentBytes(id, user, ownerId);
            if (bytesOpt.isEmpty()) {
                return notFound("Document file not found.");
            }
            StudyDocumentDto meta = metaOpt.get();
            MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
            try {
                mediaType = MediaType.parseMediaType(meta.contentType());
            } catch (Exception ignored) {
            }
            ContentDisposition disposition = ContentDisposition.attachment()
                    .filename(meta.fileName(), StandardCharsets.UTF_8)
                    .build();
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .contentType(mediaType)
                    .body(bytesOpt.get());
        } catch (Exception ex) {
            return ResponseEntity.internalServerError().body(Map.of(
                    "success", false,
                    "error", "Stored file could not be read."
            ));
        }
    }

    @DeleteMapping("/documents/{id}")
    public ResponseEntity<?> deleteDocument(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        if (studyLibraryService.deleteDocument(id, user, ownerId)) {
            return ResponseEntity.ok(Map.of("success", true, "message", "Document deleted."));
        }
        return notFound("Document not found.");
    }

    // ==================== STUDY NOTES (SUMMARIES) ====================

    @GetMapping("/notes")
    public ResponseEntity<List<StudyNoteDto>> listNotes(HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        return ResponseEntity.ok(studyLibraryService.listNotes(user, ownerId));
    }

    @GetMapping("/notes/{id}")
    public ResponseEntity<?> getNote(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        return studyLibraryService.getNote(id, user, ownerId)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> notFound("Study note not found."));
    }

    @PostMapping("/notes")
    public ResponseEntity<?> saveCustomNote(@Valid @RequestBody SaveNoteRequest payload,
                                            HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        com.studymind.model.StudyDocument doc = null;
        if (payload.getDocumentId() != null) {
            doc = studyLibraryService.findOwnedDocument(payload.getDocumentId(), user, ownerId).orElse(null);
        }
        StudyNoteDto saved = studyLibraryService.saveNote(
                payload.getTitle(),
                payload.getContent(),
                "CUSTOM_NOTE",
                doc != null ? doc.getOriginalFilename() : null,
                doc,
                user,
                ownerId
        );
        return ResponseEntity.ok(Map.of("success", true, "note", saved));
    }

    @DeleteMapping("/notes/{id}")
    public ResponseEntity<?> deleteNote(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        if (studyLibraryService.deleteNote(id, user, ownerId)) {
            return ResponseEntity.ok(Map.of("success", true, "message", "Study note deleted."));
        }
        return notFound("Study note not found.");
    }

    // ==================== QUIZZES ====================

    @GetMapping("/quizzes")
    public ResponseEntity<List<QuizDto>> listQuizzes(HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        return ResponseEntity.ok(studyLibraryService.listQuizzes(user, ownerId));
    }

    @GetMapping("/quizzes/{id}")
    public ResponseEntity<?> getQuiz(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        return studyLibraryService.getQuiz(id, user, ownerId)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> notFound("Quiz not found."));
    }

    @DeleteMapping("/quizzes/{id}")
    public ResponseEntity<?> deleteQuiz(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        if (studyLibraryService.deleteQuiz(id, user, ownerId)) {
            return ResponseEntity.ok(Map.of("success", true, "message", "Quiz deleted."));
        }
        return notFound("Quiz not found.");
    }

    // ==================== FLASHCARDS ====================

    @GetMapping("/flashcards")
    public ResponseEntity<List<FlashcardDto>> listFlashcards(HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        return ResponseEntity.ok(studyLibraryService.listFlashcards(user, ownerId));
    }

    @GetMapping("/flashcards/{id}")
    public ResponseEntity<?> getFlashcard(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        return studyLibraryService.getFlashcard(id, user, ownerId)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> notFound("Flashcard not found."));
    }

    @DeleteMapping("/flashcards/{id}")
    public ResponseEntity<?> deleteFlashcard(@PathVariable Long id, HttpServletRequest request) {
        User user = sessionResolver.resolveUser(request).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(request);
        if (studyLibraryService.deleteFlashcard(id, user, ownerId)) {
            return ResponseEntity.ok(Map.of("success", true, "message", "Flashcard deleted."));
        }
        return notFound("Flashcard not found.");
    }

    private ResponseEntity<Map<String, Object>> notFound(String message) {
        return ResponseEntity.status(404).body(Map.of("success", false, "error", message));
    }
}
