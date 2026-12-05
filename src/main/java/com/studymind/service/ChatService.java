package com.studymind.service;

import com.studymind.ai.AIService;
import com.studymind.dto.ChatResponse;
import com.studymind.model.ChatMessage;
import com.studymind.model.Conversation;
import com.studymind.model.ExtractedDocument;
import com.studymind.model.User;
import com.studymind.rag.KeywordSimilaritySearchService;
import com.studymind.rag.KeywordSimilaritySearchService.ScoredChunk;
import com.studymind.rag.TextChunk;
import com.studymind.rag.TextChunkingService;
import com.studymind.repository.ChatMessageRepository;
import com.studymind.repository.ConversationRepository;
import com.studymind.security.InputSanitizer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * ChatService coordinates conversation persistence, RAG retrieval orchestration,
 * and AI communication with strict student account ownership.
 */
@Service
public class ChatService {

    private final AIService aiService;
    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final DocumentIngestionService ingestionService;
    private final TextChunkingService chunkingService;
    private final KeywordSimilaritySearchService searchService;
    private final PromptService promptService;

    public ChatService(AIService aiService,
                       ConversationRepository conversationRepository,
                       ChatMessageRepository chatMessageRepository,
                       DocumentIngestionService ingestionService,
                       TextChunkingService chunkingService,
                       KeywordSimilaritySearchService searchService,
                       PromptService promptService) {
        this.aiService = aiService;
        this.conversationRepository = conversationRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.ingestionService = ingestionService;
        this.chunkingService = chunkingService;
        this.searchService = searchService;
        this.promptService = promptService;
    }

    @Transactional
    public Conversation createNewConversation(String title, User user, String ownerId) {
        if (title == null || title.trim().isEmpty()) {
            title = "New Study Session";
        }
        String cleanTitle = InputSanitizer.sanitizeText(title);
        if (cleanTitle.length() > 60) {
            cleanTitle = cleanTitle.substring(0, 60) + "...";
        }

        Conversation conversation;
        if (user != null) {
            conversation = new Conversation(cleanTitle, user);
        } else {
            conversation = new Conversation(cleanTitle, ownerId);
        }
        return conversationRepository.save(conversation);
    }

    @Transactional(readOnly = true)
    public List<Conversation> getUserConversations(User user, String ownerId) {
        if (user != null) {
            return conversationRepository.findByUserOrderByCreatedAtDesc(user);
        }
        if (ownerId != null && !ownerId.trim().isEmpty()) {
            return conversationRepository.findByOwnerIdOrderByCreatedAtDesc(ownerId);
        }
        return Collections.emptyList();
    }

    @Transactional(readOnly = true)
    public List<ChatMessage> getConversationMessages(Long conversationId, User user, String ownerId) {
        if (conversationId == null) {
            return Collections.emptyList();
        }

        Optional<Conversation> convOpt;
        if (user != null) {
            convOpt = conversationRepository.findByIdAndUser(conversationId, user);
        } else if (ownerId != null) {
            convOpt = conversationRepository.findByIdAndOwnerId(conversationId, ownerId);
        } else {
            return Collections.emptyList();
        }

        return convOpt.map(conv -> chatMessageRepository.findByConversationIdOrderByTimestampAsc(conv.getId()))
                .orElse(Collections.emptyList());
    }

    @Transactional
    public Optional<Conversation> renameConversation(Long conversationId, String newTitle, User user, String ownerId) {
        if (conversationId == null || newTitle == null || newTitle.trim().isEmpty()) {
            return Optional.empty();
        }

        Optional<Conversation> convOpt;
        if (user != null) {
            convOpt = conversationRepository.findByIdAndUser(conversationId, user);
        } else if (ownerId != null) {
            convOpt = conversationRepository.findByIdAndOwnerId(conversationId, ownerId);
        } else {
            return Optional.empty();
        }

        if (convOpt.isEmpty()) {
            return Optional.empty();
        }

        Conversation conversation = convOpt.get();
        String cleanTitle = InputSanitizer.sanitizeText(newTitle.trim());
        if (cleanTitle.isEmpty()) {
            cleanTitle = "Study Session";
        }
        if (cleanTitle.length() > 60) {
            cleanTitle = cleanTitle.substring(0, 60) + "...";
        }
        conversation.setTitle(cleanTitle);
        return Optional.of(conversationRepository.save(conversation));
    }

    @Transactional
    public ChatResponse processChatWithHistory(String userMessage, Long conversationId, String model, User user, String ownerId) {
        if (userMessage == null || userMessage.trim().isEmpty()) {
            return ChatResponse.failure("Message cannot be empty.");
        }

        String effectiveOwner = (user != null) ? "user:" + user.getUsername() : (ownerId != null ? ownerId : "guest:default");

        Conversation conversation;
        if (conversationId == null) {
            String derivedTitle = userMessage.trim();
            if (derivedTitle.length() > 30) {
                derivedTitle = derivedTitle.substring(0, 30) + "...";
            }
            conversation = createNewConversation(derivedTitle, user, effectiveOwner);
        } else {
            Optional<Conversation> convOpt;
            if (user != null) {
                convOpt = conversationRepository.findByIdAndUser(conversationId, user);
            } else {
                convOpt = conversationRepository.findByIdAndOwnerId(conversationId, effectiveOwner);
            }

            conversation = convOpt.orElseGet(() -> createNewConversation("Study Session", user, effectiveOwner));
        }

        // 1. Record User Message
        ChatMessage userChatMessage = new ChatMessage("user", userMessage.trim());
        conversation.addMessage(userChatMessage);
        chatMessageRepository.save(userChatMessage);

        String aiReply;
        ExtractedDocument activeDoc = ingestionService.getCurrentDocument(effectiveOwner);
        if (activeDoc != null && conversation.getActiveDocument() == null) {
            com.studymind.model.StudyDocument docEntity = ingestionService.getCurrentDocumentEntity(user, effectiveOwner);
            if (docEntity != null) {
                conversation.setActiveDocument(docEntity);
            }
        }

        if (activeDoc != null) {
            // ==========================================
            // RAG PIPELINE EXECUTION (Isolated per user)
            // ==========================================
            List<TextChunk> docChunks = chunkingService.chunkDocument(activeDoc);
            List<ScoredChunk> topChunks = searchService.findTopChunks(userMessage, docChunks, 3);

            if (topChunks.isEmpty()) {
                aiReply = PromptService.FALLBACK_NOT_FOUND_MESSAGE;
            } else {
                String ragPrompt = promptService.buildGroundedRagPrompt(userMessage, topChunks);
                aiReply = aiService.generateResponseWithModel(ragPrompt, model);
            }
        } else {
            // ==========================================
            // MULTI-TURN AI TUTOR PIPELINE
            // ==========================================
            List<ChatMessage> history = chatMessageRepository.findByConversationIdOrderByTimestampAsc(conversation.getId());
            StringBuilder promptBuilder = new StringBuilder();
            promptBuilder.append("You are StudyMind AI, a helpful, patient academic tutor. ")
                         .append("Below is the ongoing study dialogue history. Answer the student's latest question accurately:\n\n");

            for (ChatMessage msg : history) {
                if ("user".equalsIgnoreCase(msg.getSender())) {
                    promptBuilder.append("Student: ").append(msg.getContent()).append("\n");
                } else {
                    promptBuilder.append("Tutor: ").append(msg.getContent()).append("\n");
                }
            }
            promptBuilder.append("Tutor: ");
            aiReply = aiService.generateResponseWithModel(promptBuilder.toString(), model);
        }

        // 2. Save and Return AI Response
        ChatMessage aiChatMessage = new ChatMessage("ai", aiReply);
        conversation.addMessage(aiChatMessage);
        chatMessageRepository.save(aiChatMessage);

        return ChatResponse.success(aiReply, conversation.getId());
    }

    @Transactional
    public boolean deleteConversation(Long conversationId, User user, String ownerId) {
        if (conversationId == null) {
            return false;
        }

        if (user != null) {
            if (conversationRepository.findByIdAndUser(conversationId, user).isPresent()) {
                conversationRepository.deleteByIdAndUser(conversationId, user);
                return true;
            }
        } else if (ownerId != null) {
            if (conversationRepository.findByIdAndOwnerId(conversationId, ownerId).isPresent()) {
                conversationRepository.deleteByIdAndOwnerId(conversationId, ownerId);
                return true;
            }
        }
        return false;
    }

    @Transactional
    public void deleteAllUserConversations(User user, String ownerId) {
        if (user != null) {
            List<Conversation> convs = conversationRepository.findByUserOrderByCreatedAtDesc(user);
            conversationRepository.deleteAll(convs);
        } else if (ownerId != null && !ownerId.trim().isEmpty()) {
            List<Conversation> convs = conversationRepository.findByOwnerIdOrderByCreatedAtDesc(ownerId);
            conversationRepository.deleteAll(convs);
        }
    }
}
