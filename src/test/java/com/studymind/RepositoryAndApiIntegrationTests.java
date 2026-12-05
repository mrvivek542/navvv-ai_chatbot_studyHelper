package com.studymind;

import com.studymind.ai.AIService;
import com.studymind.dto.RegisterRequest;
import com.studymind.model.*;
import com.studymind.repository.*;
import com.studymind.service.UserService;
import jakarta.servlet.http.Cookie;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class RepositoryAndApiIntegrationTests {

    private static final String CSRF_TOKEN = "repo-api-test-csrf-token-4567";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AIService aiService;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StudyDocumentRepository studyDocumentRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    @Autowired
    private StudyNoteRepository studyNoteRepository;

    @Autowired
    private QuizRepository quizRepository;

    @Autowired
    private FlashcardRepository flashcardRepository;

    private User studentA;
    private User studentB;
    private MockHttpSession aliceSession;
    private MockHttpSession bobSession;

    @BeforeEach
    void setup() {
        when(aiService.generateResponse(anyString())).thenAnswer(inv -> {
            String prompt = inv.getArgument(0, String.class);
            if (prompt.contains("MCQ") || prompt.contains("multiple-choice")) {
                return """
                        Q1: What is 1NF in relational databases?
                        A) Atomic attribute values with no repeating groups
                        B) Removing all foreign keys
                        C) Encrypting every column
                        D) Storing files in BLOBs
                        Correct Answer: A
                        Explanation: First Normal Form requires atomic values in each column.

                        Q2: Which constraint checks file extensions in study_documents?
                        A) uq_users_email
                        B) chk_study_documents_file_type
                        C) idx_conversation_user
                        D) fk_chat_messages_conversation
                        Correct Answer: B
                        Explanation: chk_study_documents_file_type restricts allowed document types.
                        """;
            }
            if (prompt.contains("FLASHCARD") || prompt.toLowerCase().contains("flashcard")) {
                return """
                        CARD 1:
                        FRONT (Concept): What does Flyway manage?
                        BACK (Answer): Versioned SQL schema migrations.

                        CARD 2:
                        FRONT (Concept): What does 3NF eliminate?
                        BACK (Answer): Transitive dependencies on non-key attributes.
                        """;
            }
            return "Structured summary of relational database normalization and Flyway migrations.";
        });
        when(aiService.generateResponseWithModel(anyString(), anyString()))
                .thenReturn("Merge sort runs in O(n log n) time [Source: syllabus.txt, Page 1].");

        studentA = userRepository.findByUsername("repo_alice").orElseGet(() ->
                userService.registerStudent(new RegisterRequest(
                        "Repo Alice", "repo_alice", "repo_alice@university.edu", "StrongPass123!")));
        studentB = userRepository.findByUsername("repo_bob").orElseGet(() ->
                userService.registerStudent(new RegisterRequest(
                        "Repo Bob", "repo_bob", "repo_bob@university.edu", "StrongPass456!")));

        aliceSession = sessionFor("repo_alice");
        bobSession = sessionFor("repo_bob");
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
    @DisplayName("Unauthenticated /api/** requests return 401 JSON instead of HTML login redirect")
    void testProtectedApiReturns401JsonWhenUnauthenticated() throws Exception {
        mockMvc.perform(get("/api/chat/conversations"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success", is(false)));

        mockMvc.perform(get("/api/documents/current"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success", is(false)));

        mockMvc.perform(get("/api/library/documents"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success", is(false)));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated", is(false)));
    }

    @Test
    @DisplayName("PDF, TXT, XLSX, and legacy XLS uploads validate magic bytes and satisfy DB check constraint")
    void testAllUploadTypesAndXlsConstraint() throws Exception {
        // 1. PDF upload
        byte[] pdfBytes = createSamplePdf("Relational databases enforce entity and referential integrity.");
        mockMvc.perform(multipart("/api/documents/upload")
                        .file(new MockMultipartFile("file", "notes.pdf", "application/pdf", pdfBytes))
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.fileName", is("notes.pdf")));

        // 2. TXT upload
        mockMvc.perform(multipart("/api/documents/upload")
                        .file(new MockMultipartFile("file", "notes.txt", "text/plain",
                                "Database indexing uses B-Tree structures for fast lookup.".getBytes(StandardCharsets.UTF_8)))
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)));

        // 3. XLSX upload
        byte[] xlsxBytes = createSampleXlsx("DBMS", "B-Tree Indexing");
        mockMvc.perform(multipart("/api/documents/upload")
                        .file(new MockMultipartFile("file", "sheet.xlsx",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsxBytes))
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)));

        // 4. Legacy XLS upload
        byte[] xlsBytes = createSampleXls("LegacySheet", "Normalization 3NF");
        mockMvc.perform(multipart("/api/documents/upload")
                        .file(new MockMultipartFile("file", "legacy.xls", "application/vnd.ms-excel", xlsBytes))
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.fileName", is("legacy.xls")));

        // Verify persisted XLS record in DB
        StudyDocument latestXls = studyDocumentRepository.findTopByUserOrderByCreatedAtDesc(studentA).orElseThrow();
        assertEquals("xls", latestXls.getFileType());
        assertEquals("application/vnd.ms-excel", latestXls.getContentType());
        assertTrue(latestXls.getStorageKey().endsWith(".xls"));

        // 5. Fake XLS with invalid magic bytes must fail with 400 Bad Request
        mockMvc.perform(multipart("/api/documents/upload")
                        .file(new MockMultipartFile("file", "fake.xls", "application/vnd.ms-excel",
                                "NOT_AN_XLS_WORKBOOK".getBytes(StandardCharsets.UTF_8)))
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success", is(false)));
    }

    @Test
    @DisplayName("Repositories and Main APIs end-to-end: chat, RAG search, study tools, library download, PDF & Excel export")
    void testRepositoriesAndMainApisEndToEnd() throws Exception {
        // Upload TXT document as Alice
        mockMvc.perform(multipart("/api/documents/upload")
                        .file(new MockMultipartFile("file", "syllabus.txt", "text/plain",
                                "Merge sort has O(n log n) worst-case complexity. Third normal form removes transitive dependencies."
                                        .getBytes(StandardCharsets.UTF_8)))
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk());

        StudyDocument doc = studyDocumentRepository.findTopByUserOrderByCreatedAtDesc(studentA).orElseThrow();
        assertTrue(studyDocumentRepository.findByIdAndUser(doc.getId(), studentA).isPresent());
        assertTrue(studyDocumentRepository.findByIdAndOwnerId(doc.getId(), "user:repo_alice").isPresent());

        // RAG chunking & search endpoints
        mockMvc.perform(get("/api/search/chunks").session(aliceSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThan(0))));

        mockMvc.perform(post("/api/search/test")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"merge sort complexity\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fileName", is("syllabus.txt")));

        // Chat send -> conversation + messages persisted
        mockMvc.perform(post("/api/chat/send")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Explain merge sort\",\"model\":\"gemini-3.5-flash-lite\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.conversationId", notNullValue()));

        List<Conversation> aliceConvs = conversationRepository.findByUserOrderByCreatedAtDesc(studentA);
        assertEquals(1, aliceConvs.size());
        List<ChatMessage> msgs = chatMessageRepository.findByConversationIdOrderByTimestampAsc(aliceConvs.get(0).getId());
        assertEquals(2, msgs.size());
        assertEquals("user", msgs.get(0).getSender());
        assertEquals("ai", msgs.get(1).getSender());

        // Generate summary, MCQs, flashcards via /api/study/**
        mockMvc.perform(post("/api/study/summary")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.savedId", notNullValue()));

        mockMvc.perform(post("/api/study/mcqs")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.questionCount", is(2)));

        mockMvc.perform(post("/api/study/flashcards")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.savedCount", is(2)));

        // Verify repositories directly
        assertEquals(1, studyNoteRepository.findByUserOrderByCreatedAtDesc(studentA).size());
        List<Quiz> quizzes = quizRepository.findByUserOrderByCreatedAtDesc(studentA);
        assertEquals(1, quizzes.size());
        assertEquals(2, quizRepository.findByIdAndUser(quizzes.get(0).getId(), studentA).orElseThrow().getQuestions().size());
        assertEquals(2, flashcardRepository.findByUserOrderByCreatedAtDescCardOrderAsc(studentA).size());

        // Document download works for Alice, returns 404 for Bob
        mockMvc.perform(get("/api/library/documents/" + doc.getId() + "/download").session(aliceSession))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("syllabus.txt")));

        mockMvc.perform(get("/api/library/documents/" + doc.getId() + "/download").session(bobSession))
                .andExpect(status().isNotFound());

        // PDF & Excel exports
        MvcResult pdfRes = mockMvc.perform(post("/api/modern/export/pdf")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"DBMS Notes\",\"content\":\"1NF, 2NF, 3NF\"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn();
        assertTrue(new String(pdfRes.getResponse().getContentAsByteArray(), 0, 4, StandardCharsets.US_ASCII).startsWith("%PDF"));

        MvcResult xlsxRes = mockMvc.perform(post("/api/modern/export/excel")
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"DBMS Sheet\",\"content\":\"1NF: Atomic values\"}"))
                .andExpect(status().isOk())
                .andReturn();
        byte[] outXlsx = xlsxRes.getResponse().getContentAsByteArray();
        assertEquals('P', (char) outXlsx[0]);
        assertEquals('K', (char) outXlsx[1]);

        // Cleanup Alice's uploaded document
        mockMvc.perform(delete("/api/library/documents/" + doc.getId())
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("User repository queries work by username and email")
    void testUserRepositoryQueries() {
        assertTrue(userRepository.existsByUsername("repo_alice"));
        assertTrue(userRepository.existsByEmail("repo_alice@university.edu"));
        assertEquals(studentA.getId(), userRepository.findByUsername("repo_alice").orElseThrow().getId());
        assertEquals(studentB.getId(), userRepository.findByEmail("repo_bob@university.edu").orElseThrow().getId());
    }

    @Test
    @DisplayName("Anonymous GET /api/auth/me does not allocate HTTP sessions")
    void anonymousAuthMeDoesNotAllocateSession() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated", is(false)))
                .andReturn();
        assertNull(result.getRequest().getSession(false));
    }

    private byte[] createSamplePdf(String text) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText(text);
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private byte[] createSampleXlsx(String sheetName, String cellText) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(sheetName);
            Row row = sheet.createRow(0);
            row.createCell(0).setCellValue(cellText);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private byte[] createSampleXls(String sheetName, String cellText) throws Exception {
        try (HSSFWorkbook wb = new HSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(sheetName);
            Row row = sheet.createRow(0);
            row.createCell(0).setCellValue(cellText);
            wb.write(out);
            return out.toByteArray();
        }
    }
}
