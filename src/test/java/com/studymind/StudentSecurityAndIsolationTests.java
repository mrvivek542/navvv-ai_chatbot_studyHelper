package com.studymind;

import com.studymind.dto.RegisterRequest;
import com.studymind.model.Conversation;
import com.studymind.model.User;
import com.studymind.repository.ConversationRepository;
import com.studymind.repository.UserRepository;
import com.studymind.service.ChatService;
import com.studymind.service.DocumentIngestionService;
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

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StudentSecurityAndIsolationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private ChatService chatService;

    @Autowired
    private DocumentIngestionService ingestionService;

    private User studentA;
    private User studentB;
    private MockHttpSession aliceSession;
    private MockHttpSession bobSession;

    private static final String CSRF_TOKEN = "valid-test-csrf-token-12345";

    @BeforeEach
    void setupUsersAndSessions() {
        if (!userRepository.existsByUsername("alice_student")) {
            studentA = userService.registerStudent(new RegisterRequest(
                    "Alice Student",
                    "alice_student",
                    "alice@university.edu",
                    "SecurePass123!"
            ));
        } else {
            studentA = userRepository.findByUsername("alice_student").orElseThrow();
        }

        if (!userRepository.existsByUsername("bob_student")) {
            studentB = userService.registerStudent(new RegisterRequest(
                    "Bob Student",
                    "bob_student",
                    "bob@university.edu",
                    "SecurePass456!"
            ));
        } else {
            studentB = userRepository.findByUsername("bob_student").orElseThrow();
        }

        aliceSession = createMockUserSession("alice_student", "ROLE_STUDENT");
        bobSession = createMockUserSession("bob_student", "ROLE_STUDENT");
    }

    private MockHttpSession createMockUserSession(String username, String role) {
        MockHttpSession session = new MockHttpSession();
        SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                username,
                "password",
                Collections.singletonList(new SimpleGrantedAuthority(role))
        );
        securityContext.setAuthentication(auth);
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, securityContext);
        return session;
    }

    @Test
    @DisplayName("Registration rejects duplicate username and duplicate email")
    void testRegistrationDuplicateRejection() {
        assertThrows(IllegalArgumentException.class, () -> {
            userService.registerStudent(new RegisterRequest(
                    "Alice Duplicate",
                    "alice_student",
                    "other_email@university.edu",
                    "NewPass123!"
            ));
        });

        assertThrows(IllegalArgumentException.class, () -> {
            userService.registerStudent(new RegisterRequest(
                    "Bob Duplicate Email",
                    "bob_new_username",
                    "bob@university.edu",
                    "NewPass123!"
            ));
        });
    }

    @Test
    @DisplayName("Unauthenticated requests to study APIs are rejected with 401, 403, or redirected")
    void testUnauthenticatedAccessForbidden() throws Exception {
        mockMvc.perform(get("/api/chat/conversations"))
                .andExpect(status().is(anyOf(is(401), is(403), is(302))));

        mockMvc.perform(post("/api/chat/send")
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hello\"}"))
                .andExpect(status().is(anyOf(is(401), is(403), is(302))));

        mockMvc.perform(get("/api/documents/current"))
                .andExpect(status().is(anyOf(is(401), is(403), is(302))));
    }

    @Test
    @DisplayName("Authenticated student can list their own conversations and get current profile")
    void testAuthenticatedAccessSuccess() throws Exception {
        mockMvc.perform(get("/api/auth/me")
                        .session(aliceSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated", is(true)))
                .andExpect(jsonPath("$.username", is("alice_student")));

        mockMvc.perform(get("/api/chat/conversations")
                        .session(aliceSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", is(notNullValue())));
    }

    @Test
    @DisplayName("Cross-User Isolation: Student B cannot read, rename, or delete Student A's conversation")
    void testCrossStudentChatIsolation() throws Exception {
        // 1. Create a study session owned by Alice
        Conversation aliceSessionEntity = chatService.createNewConversation(
                "Alice Confidential Algorithm Notes",
                studentA,
                "user:alice_student"
        );
        Long conversationId = aliceSessionEntity.getId();
        assertNotNull(conversationId);

        // Add a message to Alice's conversation
        chatService.processChatWithHistory(
                "What is time complexity of merge sort?",
                conversationId,
                "gemini-3.5-flash-lite",
                studentA,
                "user:alice_student"
        );

        // 2. Student B tries to READ Alice's conversation messages -> must return empty list (not leak Alice's data)
        mockMvc.perform(get("/api/chat/conversations/" + conversationId + "/messages")
                        .session(bobSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // 3. Student B tries to RENAME Alice's conversation -> must be denied (403 or 404)
        mockMvc.perform(patch("/api/chat/conversations/" + conversationId + "/rename")
                        .session(bobSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Hacked Title by Bob\"}"))
                .andExpect(status().is(anyOf(is(403), is(404))));

        // Verify title in DB was NOT changed by Bob
        Conversation verifyConv = conversationRepository.findById(conversationId).orElseThrow();
        assertEquals("Alice Confidential Algorithm Notes", verifyConv.getTitle());

        // 4. Student B tries to DELETE Alice's conversation -> must be denied (403 or 404)
        mockMvc.perform(delete("/api/chat/conversations/" + conversationId)
                        .session(bobSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().is(anyOf(is(403), is(404))));

        // Verify conversation still exists in database
        assertTrue(conversationRepository.findById(conversationId).isPresent());

        // 5. Alice can successfully read and delete her own conversation
        mockMvc.perform(get("/api/chat/conversations/" + conversationId + "/messages")
                        .session(aliceSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThan(0))));

        mockMvc.perform(delete("/api/chat/conversations/" + conversationId)
                        .session(aliceSession)
                        .cookie(new Cookie("XSRF-TOKEN", CSRF_TOKEN))
                        .header("X-XSRF-TOKEN", CSRF_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)));

        // Verify conversation is now deleted
        assertFalse(conversationRepository.findById(conversationId).isPresent());
    }

    @Test
    @DisplayName("Cross-User Isolation: Student B cannot access Student A's uploaded study document")
    void testCrossStudentDocumentIsolation() throws Exception {
        // Valid text content for Alice's study notes
        byte[] txtBytes = "CS101 Algorithm Notes: Merge sort runs in O(N log N) time and Dijkstra uses a priority queue.".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile aliceFile = new MockMultipartFile(
                "file",
                "Alice_Midterm_Syllabus.txt",
                "text/plain",
                txtBytes
        );

        // Upload directly into Alice's partition
        ingestionService.processUploadedFile(aliceFile, "user:alice_student");

        // Alice sees her active document
        assertNotNull(ingestionService.getCurrentDocument("user:alice_student"));
        assertEquals("Alice_Midterm_Syllabus.txt", ingestionService.getCurrentDocument("user:alice_student").getFileName());

        // Bob's partition is completely empty
        assertNull(ingestionService.getCurrentDocument("user:bob_student"));

        // Bob requests /api/documents/current -> must return active: false
        mockMvc.perform(get("/api/documents/current")
                        .session(bobSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)));

        // Bob requests /api/search/chunks -> must return 400 Bad Request because Bob has no uploaded document
        mockMvc.perform(get("/api/search/chunks")
                        .session(bobSession))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("No active study document uploaded")));
    }
}
