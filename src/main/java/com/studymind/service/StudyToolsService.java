package com.studymind.service;

import com.studymind.ai.AIService;
import com.studymind.dto.FlashcardDto;
import com.studymind.dto.QuizDto;
import com.studymind.dto.StudyNoteDto;
import com.studymind.model.ExtractedDocument;
import com.studymind.model.ExtractedPage;
import com.studymind.model.StudyDocument;
import com.studymind.model.User;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * StudyToolsService coordinates active recall study aid generation
 * using the caller's isolated document and persists generated notes,
 * quizzes, and flashcards into PostgreSQL.
 */
@Service
public class StudyToolsService {

    private final AIService aiService;
    private final DocumentIngestionService ingestionService;
    private final PromptService promptService;
    private final StudyLibraryService studyLibraryService;

    public StudyToolsService(AIService aiService,
                             DocumentIngestionService ingestionService,
                             PromptService promptService,
                             StudyLibraryService studyLibraryService) {
        this.aiService = aiService;
        this.ingestionService = ingestionService;
        this.promptService = promptService;
        this.studyLibraryService = studyLibraryService;
    }

    public String generateSummary(String ownerId) {
        return generateAndSaveSummary(null, ownerId).content();
    }

    public StudyNoteDto generateAndSaveSummary(User user, String ownerId) {
        ExtractedDocument doc = getActiveDocOrThrow(ownerId);
        StudyDocument docEntity = ingestionService.getCurrentDocumentEntity(user, ownerId);
        String content = getSampledDocumentContent(doc);
        String prompt = promptService.buildSummaryPrompt(content, doc.getFileName());
        String result = aiService.generateResponse(prompt);

        return studyLibraryService.saveNote(
                "Summary: " + doc.getFileName(),
                result,
                "DOCUMENT_SUMMARY",
                doc.getFileName(),
                docEntity,
                user,
                ownerId
        );
    }

    public String generateMcqs(String ownerId) {
        ExtractedDocument doc = getActiveDocOrThrow(ownerId);
        String content = getSampledDocumentContent(doc);
        String prompt = promptService.buildMcqsPrompt(content, doc.getFileName());
        return aiService.generateResponse(prompt);
    }

    public GeneratedQuizResult generateAndSaveMcqs(User user, String ownerId) {
        ExtractedDocument doc = getActiveDocOrThrow(ownerId);
        StudyDocument docEntity = ingestionService.getCurrentDocumentEntity(user, ownerId);
        String content = getSampledDocumentContent(doc);
        String prompt = promptService.buildMcqsPrompt(content, doc.getFileName());
        String rawResult = aiService.generateResponse(prompt);

        QuizDto saved = studyLibraryService.parseAndSaveQuiz(
                "Quiz: " + doc.getFileName(),
                rawResult,
                docEntity,
                user,
                ownerId
        );
        return new GeneratedQuizResult(rawResult, saved);
    }

    public String generateFlashcards(String ownerId) {
        ExtractedDocument doc = getActiveDocOrThrow(ownerId);
        String content = getSampledDocumentContent(doc);
        String prompt = promptService.buildFlashcardsPrompt(content, doc.getFileName());
        return aiService.generateResponse(prompt);
    }

    public GeneratedFlashcardsResult generateAndSaveFlashcards(User user, String ownerId) {
        ExtractedDocument doc = getActiveDocOrThrow(ownerId);
        StudyDocument docEntity = ingestionService.getCurrentDocumentEntity(user, ownerId);
        String content = getSampledDocumentContent(doc);
        String prompt = promptService.buildFlashcardsPrompt(content, doc.getFileName());
        String rawResult = aiService.generateResponse(prompt);

        List<FlashcardDto> saved = studyLibraryService.parseAndSaveFlashcards(
                "Deck: " + doc.getFileName(),
                rawResult,
                docEntity,
                user,
                ownerId
        );
        return new GeneratedFlashcardsResult(rawResult, saved);
    }

    private ExtractedDocument getActiveDocOrThrow(String ownerId) {
        ExtractedDocument doc = ingestionService.getCurrentDocument(ownerId);
        if (doc == null) {
            throw new IllegalStateException("Please upload a study document (PDF, TXT, or Excel) first before generating study aids.");
        }
        return doc;
    }

    /**
     * Extracts text content up to a safe limit to avoid LLM context overflow.
     */
    private String getSampledDocumentContent(ExtractedDocument doc) {
        StringBuilder sb = new StringBuilder();
        int charLimit = 8000;

        for (ExtractedPage page : doc.getPages()) {
            if (sb.length() >= charLimit) break;
            sb.append("\n[Page ").append(page.getPageNumber()).append("]\n");
            sb.append(page.getContent());
        }

        if (sb.length() > charLimit) {
            return sb.substring(0, charLimit) + "... [Content truncated for summary]";
        }
        return sb.toString().trim();
    }

    public record GeneratedQuizResult(String rawText, QuizDto quiz) {
    }

    public record GeneratedFlashcardsResult(String rawText, List<FlashcardDto> cards) {
    }
}
