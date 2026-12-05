package com.studymind;

import com.studymind.dto.FlashcardDto;
import com.studymind.dto.QuizDto;
import com.studymind.dto.RegisterRequest;
import com.studymind.model.StudyDocument;
import com.studymind.model.User;
import com.studymind.repository.*;
import com.studymind.service.FileStorageService;
import com.studymind.service.StudyLibraryService;
import com.studymind.service.UserService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StudyLibraryAndPersistenceTests {

    private static final String CSRF_TOKEN = "library-test-csrf-token-98765";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StudyDocumentRepository documentRepository;

    @Autowired
    private StudyNoteRepository noteRepository;

    @Autowired
    private QuizRepository quizRepository;

    @Autowired
    private FlashcardRepository flashcardRepository;

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private StudyLibraryService studyLibraryService;

    private User alice;
    private User bob;
    private MockHttpSession aliceSession;
    private MockHttpSession bobSession;

    @BeforeEach
    void setup() {
        alice = userRepository.findByUsername("lib_alice").orElseGet(() ->
                userService.registerStudent(new RegisterRequest(
                        "Library Alice", "lib_alice", "lib_alice@university.edu", "StrongPass123!")));
        bob = userRepository.findByUsername("lib_bob").orElseGet(() ->
                userService.registerStudent(new RegisterRequest(
                        "Library Bob", "lib_bob", "lib_bob@university.edu", "StrongPass456!")));

        aliceSession = sessionFor("lib_alice");
        bobSession = sessionFor("lib_bob");
    }

    private MockHttpSession sessionFor(String username) {
        MockHttpSession session = new MockHttpSession();
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                username, "pw", Collections.singletonList(new SimpleGrantedAuthority("ROLE_STUDENT"))));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, ctx);
        return session;
    }

    @Test
    @DisplayName("Document upload persists metadata in DB, stores bytes outside DB, supports activation and cleanup on delete")
    void testDocumentExternalStorageAndLifecycle() throws Exception {
        MockMultipartFile txtFile = new MockMultipartFile(
                "file",
                "PostgreSQL_Normalization.txt",
                "text/plain",
                "First normal form eliminates repeating groups. Third normal form removes transitive dependencies.".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/documents/upload")
                        .file(txtFile)
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.fileName", is("PostgreSQL_Normalization.txt")));

        List<StudyDocument> aliceDocs = documentRepository.findByUserOrderByCreatedAtDesc(alice);
        assertEquals(1, aliceDocs.size());
        StudyDocument doc = aliceDocs.get(0);
        assertTrue(fileStorageService.exists(doc.getStorageKey()), "Raw file should exist on external disk storage");
        assertEquals(64, doc.getSha256Checksum().length());

        // Clear active in-memory chat document, then reactivate from saved library
        mockMvc.perform(delete("/api/documents/clear")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/library/documents/" + doc.getId() + "/activate")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.document.fileName", is("PostgreSQL_Normalization.txt")));

        // Bob cannot read, activate, or delete Alice's saved document
        mockMvc.perform(get("/api/library/documents/" + doc.getId()).session(bobSession))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/library/documents/" + doc.getId())
                        .session(bobSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isNotFound());

        // Alice deletes her document -> DB metadata and disk file are both removed
        String key = doc.getStorageKey();
        mockMvc.perform(delete("/api/library/documents/" + doc.getId())
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)));

        assertFalse(documentRepository.findById(doc.getId()).isPresent());
        assertFalse(fileStorageService.exists(key), "External file should be removed when document metadata is deleted");
    }

    @Test
    @DisplayName("Study notes validation and CRUD respect student ownership")
    void testNotesValidationAndOwnership() throws Exception {
        // Invalid blank note must return 400 Bad Request
        mockMvc.perform(post("/api/library/notes")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"content\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success", is(false)));

        // Valid note saves cleanly
        mockMvc.perform(post("/api/library/notes")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"DBMS Review 2\",\"content\":\"ACID stands for Atomicity, Consistency, Isolation, Durability.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.note.title", is("DBMS Review 2")));

        Long noteId = noteRepository.findByUserOrderByCreatedAtDesc(alice).get(0).getId();

        // Bob cannot view or delete Alice's note
        mockMvc.perform(get("/api/library/notes/" + noteId).session(bobSession))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/library/notes/" + noteId)
                        .session(bobSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isNotFound());

        // Alice can list, open, and delete her note
        mockMvc.perform(get("/api/library/notes").session(aliceSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        mockMvc.perform(delete("/api/library/notes/" + noteId)
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)));
    }

    @Test
    @DisplayName("Generated MCQs and Flashcards parse into normalized tables and enforce owner isolation")
    void testQuizAndFlashcardParsingAndIsolation() throws Exception {
        String sampleQuiz = """
                Q1: What does 3NF eliminate?
                A) Primary keys
                B) Transitive dependencies
                C) Foreign keys
                D) Indexes
                Correct Answer: B
                Explanation: Third normal form removes transitive dependencies on non-key attributes.

                Q2: Which SQL tool manages versioned schema migrations here?
                A) Flyway
                B) Jsoup
                C) PDFBox
                D) POI
                Correct Answer: A
                Explanation: Flyway executes versioned SQL migrations cleanly.
                """;

        QuizDto quiz = studyLibraryService.parseAndSaveQuiz(
                "DBMS Quiz", sampleQuiz, null, alice, "user:lib_alice");
        assertEquals(2, quiz.questionCount());
        assertEquals("B", quiz.questions().get(0).correctOption());
        assertEquals("A", quiz.questions().get(1).correctOption());
        assertEquals(1, quizRepository.findByUserOrderByCreatedAtDesc(alice).size());

        String sampleCards = """
                CARD 1:
                FRONT (Concept): Normalization
                BACK (Answer): Structuring relational tables to reduce redundancy and anomalies.

                CARD 2:
                FRONT (Concept): Flyway
                BACK (Answer): Versioned database migration framework.
                """;

        List<FlashcardDto> cards = studyLibraryService.parseAndSaveFlashcards(
                "DBMS Deck", sampleCards, null, alice, "user:lib_alice");
        assertEquals(2, cards.size());
        assertEquals(2, flashcardRepository.findByUserOrderByCreatedAtDescCardOrderAsc(alice).size());

        // Bob cannot open Alice's quiz or flashcards
        mockMvc.perform(get("/api/library/quizzes/" + quiz.id()).session(bobSession))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/library/flashcards/" + cards.get(0).id()).session(bobSession))
                .andExpect(status().isNotFound());

        // Alice can open her quiz with normalized questions
        mockMvc.perform(get("/api/library/quizzes/" + quiz.id()).session(aliceSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions", hasSize(2)))
                .andExpect(jsonPath("$.questions[0].correctOption", is("B")));
    }
}
