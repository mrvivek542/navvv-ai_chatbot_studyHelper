package com.studymind.controller;

import com.studymind.dto.DocumentUploadResponse;
import com.studymind.model.ExtractedDocument;
import com.studymind.security.UserSessionResolver;
import com.studymind.service.DocumentIngestionService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST API Controller handling document uploads and file status with per-user isolation.
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentApiController {

    private static final Logger logger = LoggerFactory.getLogger(DocumentApiController.class);

    private final DocumentIngestionService ingestionService;
    private final UserSessionResolver sessionResolver;

    public DocumentApiController(DocumentIngestionService ingestionService, UserSessionResolver sessionResolver) {
        this.ingestionService = ingestionService;
        this.sessionResolver = sessionResolver;
    }

    @PostMapping("/upload")
    public ResponseEntity<DocumentUploadResponse> uploadFile(@RequestParam("file") MultipartFile file,
                                                            HttpServletRequest request) {
        String ownerId = sessionResolver.resolveOwnerId(request);
        com.studymind.model.User user = sessionResolver.resolveUser(request).orElse(null);
        try {
            ExtractedDocument doc = ingestionService.processUploadedFile(file, ownerId, user);
            return ResponseEntity.ok(DocumentUploadResponse.success(
                    "Study file uploaded and processed successfully!",
                    doc.getFileName(),
                    doc.getTotalPages(),
                    doc.getTotalWords()
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(DocumentUploadResponse.failure(ex.getMessage()));
        } catch (Exception ex) {
            logger.error("Unexpected error parsing uploaded document: {}", ex.getMessage());
            return ResponseEntity.internalServerError().body(DocumentUploadResponse.failure(
                    "An error occurred while parsing the document. Please verify the file is valid and retry."));
        }
    }

    @GetMapping("/current")
    public ResponseEntity<?> getCurrentDocument(HttpServletRequest request) {
        String ownerId = sessionResolver.resolveOwnerId(request);
        ExtractedDocument doc = ingestionService.getCurrentDocument(ownerId);
        if (doc == null) {
            return ResponseEntity.ok().body(new Object() {
                public final boolean active = false;
            });
        }
        return ResponseEntity.ok(new Object() {
            public final boolean active = true;
            public final String fileName = doc.getFileName();
            public final String fileType = doc.getFileType();
            public final int totalPages = doc.getTotalPages();
            public final int totalWords = doc.getTotalWords();
        });
    }

    @DeleteMapping("/clear")
    public ResponseEntity<?> clearDocument(HttpServletRequest request) {
        String ownerId = sessionResolver.resolveOwnerId(request);
        ingestionService.clearCurrentDocument(ownerId);
        return ResponseEntity.ok().build();
    }
}
