package com.studymind.controller;

import com.studymind.dto.ChatRequest;
import com.studymind.dto.ChatResponse;
import com.studymind.model.Conversation;
import com.studymind.model.User;
import com.studymind.security.InputSanitizer;
import com.studymind.security.UserSessionResolver;
import com.studymind.service.ChatService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Optional;

/**
 * REST API Controller handling AI Chat requests with strict student account isolation.
 */
@RestController
@RequestMapping("/api/chat")
public class ChatApiController {

    private final ChatService chatService;
    private final UserSessionResolver sessionResolver;

    public ChatApiController(ChatService chatService, UserSessionResolver sessionResolver) {
        this.chatService = chatService;
        this.sessionResolver = sessionResolver;
    }

    @PostMapping("/send")
    public ResponseEntity<ChatResponse> sendMessage(@Valid @RequestBody ChatRequest request, HttpServletRequest httpRequest) {
        if (request == null || request.getMessage() == null) {
            return ResponseEntity.badRequest().body(ChatResponse.failure("Message cannot be empty."));
        }

        String rawMessage = request.getMessage().trim();
        if (rawMessage.length() > 4000) {
            return ResponseEntity.badRequest().body(ChatResponse.failure("Message exceeds maximum length of 4,000 characters."));
        }

        String sanitizedMessage = InputSanitizer.sanitizeText(rawMessage);
        if (sanitizedMessage.isEmpty()) {
            return ResponseEntity.badRequest().body(ChatResponse.failure("Message cannot be empty or contain only unsafe characters."));
        }

        User user = sessionResolver.resolveUser(httpRequest).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(httpRequest);

        try {
            ChatResponse response = chatService.processChatWithHistory(
                    sanitizedMessage,
                    request.getConversationId(),
                    request.getModel(),
                    user,
                    ownerId
            );
            return ResponseEntity.ok(response);
        } catch (Exception ex) {
            return ResponseEntity.ok(ChatResponse.failure("An error occurred while communicating with the AI tutor."));
        }
    }

    @GetMapping("/conversations")
    public ResponseEntity<?> getConversations(HttpServletRequest httpRequest) {
        User user = sessionResolver.resolveUser(httpRequest).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(httpRequest);
        return ResponseEntity.ok(chatService.getUserConversations(user, ownerId));
    }

    @GetMapping("/conversations/{id}/messages")
    public ResponseEntity<?> getConversationMessages(@PathVariable Long id, HttpServletRequest httpRequest) {
        User user = sessionResolver.resolveUser(httpRequest).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(httpRequest);
        return ResponseEntity.ok(chatService.getConversationMessages(id, user, ownerId));
    }

    @PatchMapping("/conversations/{id}/rename")
    public ResponseEntity<?> renameConversation(@PathVariable Long id,
                                               @RequestBody Map<String, String> body,
                                               HttpServletRequest httpRequest) {
        String newTitle = body != null ? body.get("title") : null;
        if (newTitle == null || newTitle.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "Title cannot be empty."));
        }

        User user = sessionResolver.resolveUser(httpRequest).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(httpRequest);

        Optional<Conversation> renamed = chatService.renameConversation(id, newTitle, user, ownerId);
        if (renamed.isPresent()) {
            return ResponseEntity.ok(Map.of("success", true, "title", renamed.get().getTitle()));
        } else {
            return ResponseEntity.status(404).body(Map.of("success", false, "error", "Conversation not found or not owned by user."));
        }
    }

    @DeleteMapping("/conversations/{id}")
    public ResponseEntity<?> deleteConversation(@PathVariable Long id, HttpServletRequest httpRequest) {
        User user = sessionResolver.resolveUser(httpRequest).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(httpRequest);
        boolean deleted = chatService.deleteConversation(id, user, ownerId);
        if (deleted) {
            return ResponseEntity.ok().body(Map.of("success", true, "message", "Session deleted."));
        } else {
            return ResponseEntity.status(404).body(Map.of("success", false, "error", "Conversation not found or not owned by user."));
        }
    }

    @DeleteMapping("/conversations")
    public ResponseEntity<?> deleteAllConversations(HttpServletRequest httpRequest) {
        User user = sessionResolver.resolveUser(httpRequest).orElse(null);
        String ownerId = sessionResolver.resolveOwnerId(httpRequest);
        chatService.deleteAllUserConversations(user, ownerId);
        return ResponseEntity.ok().body(Map.of("success", true, "message", "All your sessions have been cleared."));
    }
}
