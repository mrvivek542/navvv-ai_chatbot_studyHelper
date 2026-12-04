package com.studymind.controller;

import com.studymind.dto.StudyNoteDto;
import com.studymind.model.User;
import com.studymind.security.UserSessionResolver;
import com.studymind.service.StudyToolsService;
import com.studymind.service.StudyToolsService.GeneratedFlashcardsResult;
import com.studymind.service.StudyToolsService.GeneratedQuizResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * REST API Controller for Active Recall Study Aids with per-user document isolation
 * and automatic PostgreSQL persistence.
 */
@RestController
@RequestMapping("/api/study")
public class StudyToolsApiController {

    private final StudyToolsService studyToolsService;
    private final UserSessionResolver sessionResolver;

    public StudyToolsApiController(StudyToolsService studyToolsService, UserSessionResolver sessionResolver) {
        this.studyToolsService = studyToolsService;
        this.sessionResolver = sessionResolver;
    }

    @PostMapping("/summary")
    public ResponseEntity<?> generateSummary(HttpServletRequest request) {
        String ownerId = sessionResolver.resolveOwnerId(request);
        User user = sessionResolver.resolveUser(request).orElse(null);
        try {
            StudyNoteDto note = studyToolsService.generateAndSaveSummary(user, ownerId);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "data", note.content(),
                    "savedId", note.id()
            ));
        } catch (IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "Failed to generate summary."));
        }
    }

    @PostMapping("/mcqs")
    public ResponseEntity<?> generateMcqs(HttpServletRequest request) {
        String ownerId = sessionResolver.resolveOwnerId(request);
        User user = sessionResolver.resolveUser(request).orElse(null);
        try {
            GeneratedQuizResult result = studyToolsService.generateAndSaveMcqs(user, ownerId);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "data", result.rawText(),
                    "savedId", result.quiz().id(),
                    "questionCount", result.quiz().questionCount()
            ));
        } catch (IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "Failed to generate MCQs."));
        }
    }

    @PostMapping("/flashcards")
    public ResponseEntity<?> generateFlashcards(HttpServletRequest request) {
        String ownerId = sessionResolver.resolveOwnerId(request);
        User user = sessionResolver.resolveUser(request).orElse(null);
        try {
            GeneratedFlashcardsResult result = studyToolsService.generateAndSaveFlashcards(user, ownerId);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "data", result.rawText(),
                    "savedCount", result.cards().size()
            ));
        } catch (IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "Failed to generate flashcards."));
        }
    }
}
