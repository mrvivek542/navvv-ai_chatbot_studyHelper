package com.studymind.service;

import com.studymind.dto.*;
import com.studymind.model.*;
import com.studymind.repository.*;
import com.studymind.security.InputSanitizer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * StudyLibraryService manages persistent study artifacts (uploaded documents,
 * study notes/summaries, quizzes + questions, and flashcards) with strict user/owner isolation.
 */
@Service
public class StudyLibraryService {

    private static final Pattern QUESTION_BLOCK_PATTERN = Pattern.compile(
            "(?im)(?:^|\\n)\\s*(?:\\*{0,2})Q\\s*(\\d+)\\s*[:.)]\\s*(?:\\*{0,2})\\s*(.+?)(?=\\n\\s*(?:\\*{0,2})A\\s*[).:])",
            Pattern.DOTALL
    );

    private static final Pattern CARD_BLOCK_PATTERN = Pattern.compile(
            "(?is)CARD\\s*(\\d+)\\s*[:.]?\\s*\\n+\\s*(?:\\*{0,2})FRONT(?:\\s*\\([^)]*\\))?\\s*:\\s*(?:\\*{0,2})\\s*(.+?)\\n+\\s*(?:\\*{0,2})BACK(?:\\s*\\([^)]*\\))?\\s*:\\s*(?:\\*{0,2})\\s*(.+?)(?=(?:\\n\\s*CARD\\s*\\d+)|\\z)"
    );

    private final StudyDocumentRepository documentRepository;
    private final StudyNoteRepository noteRepository;
    private final QuizRepository quizRepository;
    private final FlashcardRepository flashcardRepository;
    private final FileStorageService fileStorageService;
    private final DocumentIngestionService ingestionService;

    public StudyLibraryService(StudyDocumentRepository documentRepository,
                               StudyNoteRepository noteRepository,
                               QuizRepository quizRepository,
                               FlashcardRepository flashcardRepository,
                               FileStorageService fileStorageService,
                               DocumentIngestionService ingestionService) {
        this.documentRepository = documentRepository;
        this.noteRepository = noteRepository;
        this.quizRepository = quizRepository;
        this.flashcardRepository = flashcardRepository;
        this.fileStorageService = fileStorageService;
        this.ingestionService = ingestionService;
    }

    // ==================== DOCUMENTS ====================

    @Transactional(readOnly = true)
    public List<StudyDocumentDto> listDocuments(User user, String ownerId) {
        List<StudyDocument> docs = (user != null)
                ? documentRepository.findByUserOrderByCreatedAtDesc(user)
                : documentRepository.findByOwnerIdOrderByCreatedAtDesc(ownerId);
        return docs.stream().map(this::toDocumentDto).toList();
    }

    @Transactional(readOnly = true)
    public Optional<StudyDocumentDto> getDocument(Long id, User user, String ownerId) {
        return findOwnedDocument(id, user, ownerId).map(this::toDocumentDto);
    }

    @Transactional(readOnly = true)
    public Optional<StudyDocumentDto> activateDocument(Long id, User user, String ownerId) throws Exception {
        Optional<StudyDocument> opt = findOwnedDocument(id, user, ownerId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        StudyDocument doc = opt.get();
        String effectiveOwner = resolveEffectiveOwner(user, ownerId);
        ingestionService.activateDocument(doc, effectiveOwner);
        return Optional.of(toDocumentDto(doc));
    }

    @Transactional(readOnly = true)
    public Optional<byte[]> loadDocumentBytes(Long id, User user, String ownerId) throws Exception {
        Optional<StudyDocument> opt = findOwnedDocument(id, user, ownerId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(fileStorageService.load(opt.get().getStorageKey()));
    }

    @Transactional(readOnly = true)
    public Optional<StudyDocument> findOwnedDocument(Long id, User user, String ownerId) {
        if (id == null) return Optional.empty();
        if (user != null) {
            return documentRepository.findByIdAndUser(id, user);
        }
        return ownerId != null ? documentRepository.findByIdAndOwnerId(id, ownerId) : Optional.empty();
    }

    @Transactional
    public boolean deleteDocument(Long id, User user, String ownerId) {
        Optional<StudyDocument> opt = findOwnedDocument(id, user, ownerId);
        if (opt.isEmpty()) {
            return false;
        }
        StudyDocument doc = opt.get();
        String storageKey = doc.getStorageKey();
        String effectiveOwner = resolveEffectiveOwner(user, ownerId);

        documentRepository.delete(doc);
        documentRepository.flush();
        fileStorageService.deleteIfExists(storageKey);
        ingestionService.evictIfActive(effectiveOwner, id);
        return true;
    }

    // ==================== STUDY NOTES (SUMMARIES) ====================

    @Transactional
    public StudyNoteDto saveNote(String title, String content, String sourceType, String sourceReference,
                                 StudyDocument document, User user, String ownerId) {
        StudyNote note = new StudyNote();
        note.setUser(user);
        note.setOwnerId(resolveEffectiveOwner(user, ownerId));
        note.setDocument(document);
        note.setSourceType(sourceType != null ? sourceType : "CUSTOM_NOTE");
        note.setSourceReference(truncate(sourceReference, 500));
        note.setTitle(truncate(InputSanitizer.sanitizeText(title), 160));
        note.setContent(content != null ? content.trim() : "");
        return toNoteDto(noteRepository.save(note));
    }

    @Transactional(readOnly = true)
    public List<StudyNoteDto> listNotes(User user, String ownerId) {
        List<StudyNote> notes = (user != null)
                ? noteRepository.findByUserOrderByCreatedAtDesc(user)
                : noteRepository.findByOwnerIdOrderByCreatedAtDesc(ownerId);
        return notes.stream().map(this::toNoteDto).toList();
    }

    @Transactional(readOnly = true)
    public Optional<StudyNoteDto> getNote(Long id, User user, String ownerId) {
        return findOwnedNote(id, user, ownerId).map(this::toNoteDto);
    }

    @Transactional
    public boolean deleteNote(Long id, User user, String ownerId) {
        Optional<StudyNote> opt = findOwnedNote(id, user, ownerId);
        if (opt.isEmpty()) return false;
        noteRepository.delete(opt.get());
        return true;
    }

    private Optional<StudyNote> findOwnedNote(Long id, User user, String ownerId) {
        if (id == null) return Optional.empty();
        if (user != null) return noteRepository.findByIdAndUser(id, user);
        return ownerId != null ? noteRepository.findByIdAndOwnerId(id, ownerId) : Optional.empty();
    }

    // ==================== QUIZZES & QUESTIONS ====================

    @Transactional
    public QuizDto parseAndSaveQuiz(String title, String rawMcqText, StudyDocument document, User user, String ownerId) {
        Quiz quiz = new Quiz();
        quiz.setUser(user);
        quiz.setOwnerId(resolveEffectiveOwner(user, ownerId));
        quiz.setDocument(document);
        quiz.setTitle(truncate(InputSanitizer.sanitizeText(title), 160));

        List<QuizQuestion> parsed = parseQuestions(rawMcqText);
        if (parsed.isEmpty()) {
            // Preserve raw quiz output as single fallback item so generated material is never lost
            QuizQuestion fallback = new QuizQuestion();
            fallback.setQuestionOrder(1);
            fallback.setQuestionText(rawMcqText != null ? rawMcqText.trim() : "Generated Quiz");
            fallback.setOptionA("Review generated question text");
            fallback.setOptionB("Option B");
            fallback.setOptionC("Option C");
            fallback.setOptionD("Option D");
            fallback.setCorrectOption("A");
            fallback.setExplanation("Stored in raw format when structured options were not detected.");
            quiz.addQuestion(fallback);
        } else {
            for (QuizQuestion q : parsed) {
                quiz.addQuestion(q);
            }
        }

        Quiz saved = quizRepository.save(quiz);
        return toQuizDto(saved, true);
    }

    @Transactional(readOnly = true)
    public List<QuizDto> listQuizzes(User user, String ownerId) {
        List<Quiz> quizzes = (user != null)
                ? quizRepository.findByUserOrderByCreatedAtDesc(user)
                : quizRepository.findByOwnerIdOrderByCreatedAtDesc(ownerId);
        return quizzes.stream().map(q -> toQuizDto(q, false)).toList();
    }

    @Transactional(readOnly = true)
    public Optional<QuizDto> getQuiz(Long id, User user, String ownerId) {
        return findOwnedQuiz(id, user, ownerId).map(q -> toQuizDto(q, true));
    }

    @Transactional
    public boolean deleteQuiz(Long id, User user, String ownerId) {
        Optional<Quiz> opt = findOwnedQuiz(id, user, ownerId);
        if (opt.isEmpty()) return false;
        quizRepository.delete(opt.get());
        return true;
    }

    private Optional<Quiz> findOwnedQuiz(Long id, User user, String ownerId) {
        if (id == null) return Optional.empty();
        if (user != null) return quizRepository.findByIdAndUser(id, user);
        return ownerId != null ? quizRepository.findByIdAndOwnerId(id, ownerId) : Optional.empty();
    }

    // ==================== FLASHCARDS ====================

    @Transactional
    public List<FlashcardDto> parseAndSaveFlashcards(String deckTitle, String rawCardsText,
                                                      StudyDocument document, User user, String ownerId) {
        String effectiveOwner = resolveEffectiveOwner(user, ownerId);
        String cleanDeck = truncate(InputSanitizer.sanitizeText(deckTitle), 160);
        List<Flashcard> cards = new ArrayList<>();

        Matcher m = CARD_BLOCK_PATTERN.matcher(rawCardsText != null ? rawCardsText : "");
        int order = 1;
        while (m.find()) {
            Flashcard card = new Flashcard();
            card.setUser(user);
            card.setOwnerId(effectiveOwner);
            card.setDocument(document);
            card.setDeckTitle(cleanDeck);
            card.setCardOrder(order++);
            card.setFrontText(m.group(2).trim());
            card.setBackText(m.group(3).trim());
            cards.add(card);
        }

        if (cards.isEmpty() && rawCardsText != null && !rawCardsText.isBlank()) {
            Flashcard fallback = new Flashcard();
            fallback.setUser(user);
            fallback.setOwnerId(effectiveOwner);
            fallback.setDocument(document);
            fallback.setDeckTitle(cleanDeck);
            fallback.setCardOrder(1);
            fallback.setFrontText(cleanDeck);
            fallback.setBackText(rawCardsText.trim());
            cards.add(fallback);
        }

        List<Flashcard> saved = flashcardRepository.saveAll(cards);
        return saved.stream().map(this::toFlashcardDto).toList();
    }

    @Transactional(readOnly = true)
    public List<FlashcardDto> listFlashcards(User user, String ownerId) {
        List<Flashcard> cards = (user != null)
                ? flashcardRepository.findByUserOrderByCreatedAtDescCardOrderAsc(user)
                : flashcardRepository.findByOwnerIdOrderByCreatedAtDescCardOrderAsc(ownerId);
        return cards.stream().map(this::toFlashcardDto).toList();
    }

    @Transactional(readOnly = true)
    public Optional<FlashcardDto> getFlashcard(Long id, User user, String ownerId) {
        return findOwnedFlashcard(id, user, ownerId).map(this::toFlashcardDto);
    }

    @Transactional
    public boolean deleteFlashcard(Long id, User user, String ownerId) {
        Optional<Flashcard> opt = findOwnedFlashcard(id, user, ownerId);
        if (opt.isEmpty()) return false;
        flashcardRepository.delete(opt.get());
        return true;
    }

    private Optional<Flashcard> findOwnedFlashcard(Long id, User user, String ownerId) {
        if (id == null) return Optional.empty();
        if (user != null) return flashcardRepository.findByIdAndUser(id, user);
        return ownerId != null ? flashcardRepository.findByIdAndOwnerId(id, ownerId) : Optional.empty();
    }

    // ==================== PARSING & MAPPING HELPERS ====================

    private List<QuizQuestion> parseQuestions(String rawText) {
        List<QuizQuestion> list = new ArrayList<>();
        if (rawText == null || rawText.isBlank()) return list;

        // Split by Q1:, Q2:, etc.
        String[] blocks = rawText.split("(?im)(?=^\\s*(?:\\*{0,2})Q\\s*\\d+\\s*[:.)])");
        int order = 1;
        for (String block : blocks) {
            String trimmed = block.trim();
            if (!trimmed.matches("(?is)^(?:\\*{0,2})Q\\s*\\d+.*")) {
                continue;
            }
            String qText = extractBetween(trimmed, "(?im)^\\s*(?:\\*{0,2})Q\\s*\\d+\\s*[:.)]\\s*(?:\\*{0,2})\\s*", "(?im)\\n\\s*(?:\\*{0,2})A\\s*[).:]");
            String optA = extractOption(trimmed, "A", "B");
            String optB = extractOption(trimmed, "B", "C");
            String optC = extractOption(trimmed, "C", "D");
            String optD = extractOptionD(trimmed);
            String correct = extractCorrectOption(trimmed);
            String explanation = extractExplanation(trimmed);

            if (qText != null && optA != null && optB != null && optC != null && optD != null) {
                QuizQuestion qq = new QuizQuestion();
                qq.setQuestionOrder(order++);
                qq.setQuestionText(qText.trim());
                qq.setOptionA(optA.trim());
                qq.setOptionB(optB.trim());
                qq.setOptionC(optC.trim());
                qq.setOptionD(optD.trim());
                qq.setCorrectOption(correct);
                qq.setExplanation(explanation != null ? explanation.trim() : null);
                list.add(qq);
            }
        }
        return list;
    }

    private String extractBetween(String text, String startRegex, String endRegex) {
        Matcher start = Pattern.compile(startRegex).matcher(text);
        if (!start.find()) return null;
        int from = start.end();
        Matcher end = Pattern.compile(endRegex).matcher(text);
        if (end.find(from)) {
            return text.substring(from, end.start());
        }
        return null;
    }

    private String extractOption(String block, String letter, String nextLetter) {
        return extractBetween(
                block,
                "(?im)(?:^|\\n)\\s*(?:\\*{0,2})" + letter + "\\s*[).:]\\s*(?:\\*{0,2})\\s*",
                "(?im)\\n\\s*(?:\\*{0,2})" + nextLetter + "\\s*[).:]"
        );
    }

    private String extractOptionD(String block) {
        Matcher m = Pattern.compile(
                "(?is)(?:^|\\n)\\s*(?:\\*{0,2})D\\s*[).:]\\s*(?:\\*{0,2})\\s*(.+?)(?=\\n\\s*(?:\\*{0,2})Correct\\s+Answer|\\n\\s*(?:\\*{0,2})Answer|\\z)"
        ).matcher(block);
        return m.find() ? m.group(1) : null;
    }

    private String extractCorrectOption(String block) {
        Matcher m = Pattern.compile("(?im)(?:Correct\\s+Answer|Answer)\\s*:\\s*(?:\\*{0,2})\\s*([A-D])").matcher(block);
        return m.find() ? m.group(1).toUpperCase(Locale.ROOT) : "A";
    }

    private String extractExplanation(String block) {
        Matcher m = Pattern.compile("(?is)Explanation\\s*:\\s*(?:\\*{0,2})\\s*(.+)$").matcher(block);
        return m.find() ? m.group(1).trim() : null;
    }

    private StudyDocumentDto toDocumentDto(StudyDocument doc) {
        return new StudyDocumentDto(
                doc.getId(),
                doc.getOriginalFilename(),
                doc.getFileType(),
                doc.getContentType(),
                doc.getFileSizeBytes(),
                doc.getPageCount(),
                doc.getWordCount(),
                doc.getCreatedAt(),
                fileStorageService.exists(doc.getStorageKey())
        );
    }

    private StudyNoteDto toNoteDto(StudyNote note) {
        StudyDocument doc = note.getDocument();
        return new StudyNoteDto(
                note.getId(),
                doc != null ? doc.getId() : null,
                doc != null ? doc.getOriginalFilename() : null,
                note.getSourceType(),
                note.getSourceReference(),
                note.getTitle(),
                note.getContent(),
                note.getCreatedAt()
        );
    }

    private QuizDto toQuizDto(Quiz quiz, boolean includeQuestions) {
        StudyDocument doc = quiz.getDocument();
        List<QuizQuestionDto> qDtos = includeQuestions
                ? quiz.getQuestions().stream().map(q -> new QuizQuestionDto(
                        q.getId(),
                        q.getQuestionOrder(),
                        q.getQuestionText(),
                        q.getOptionA(),
                        q.getOptionB(),
                        q.getOptionC(),
                        q.getOptionD(),
                        q.getCorrectOption(),
                        q.getExplanation()
                )).toList()
                : List.of();
        return new QuizDto(
                quiz.getId(),
                doc != null ? doc.getId() : null,
                doc != null ? doc.getOriginalFilename() : null,
                quiz.getTitle(),
                quiz.getQuestionCount(),
                quiz.getCreatedAt(),
                qDtos
        );
    }

    private FlashcardDto toFlashcardDto(Flashcard card) {
        StudyDocument doc = card.getDocument();
        return new FlashcardDto(
                card.getId(),
                doc != null ? doc.getId() : null,
                doc != null ? doc.getOriginalFilename() : null,
                card.getDeckTitle(),
                card.getCardOrder(),
                card.getFrontText(),
                card.getBackText(),
                card.getCreatedAt()
        );
    }

    private String resolveEffectiveOwner(User user, String ownerId) {
        if (user != null) {
            return "user:" + user.getUsername();
        }
        return (ownerId != null && !ownerId.isBlank()) ? ownerId.trim() : "guest:default";
    }

    private String truncate(String val, int maxLen) {
        if (val == null) return null;
        String trimmed = val.trim();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }
}
