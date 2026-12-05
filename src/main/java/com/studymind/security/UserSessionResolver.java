package com.studymind.security;

import com.studymind.model.User;
import com.studymind.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.Optional;
import java.util.UUID;

/**
 * UserSessionResolver reliably resolves an isolation identifier and User entity for each student
 * to prevent multi-tenant cross-user access to documents and conversations.
 */
@Component
public class UserSessionResolver {

    private static final String SESSION_USER_KEY = "STUDYMIND_USER_ID";
    private final UserRepository userRepository;

    public UserSessionResolver(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public String resolveOwnerId(HttpServletRequest request) {
        if (request == null) {
            return "guest:anonymous";
        }

        Principal principal = request.getUserPrincipal();
        if (principal != null && principal.getName() != null && !principal.getName().trim().isEmpty()) {
            return "user:" + principal.getName().trim();
        }

        HttpSession session = request.getSession(true);
        synchronized (session) {
            String sessionUserId = (String) session.getAttribute(SESSION_USER_KEY);
            if (sessionUserId == null || sessionUserId.trim().isEmpty()) {
                sessionUserId = "guest:" + UUID.randomUUID();
                session.setAttribute(SESSION_USER_KEY, sessionUserId);
            }
            return sessionUserId;
        }
    }

    public Optional<User> resolveUser(HttpServletRequest request) {
        if (request == null) {
            return Optional.empty();
        }
        Principal principal = request.getUserPrincipal();
        if (principal != null && principal.getName() != null && !principal.getName().trim().isEmpty()) {
            return userRepository.findByUsername(principal.getName().trim());
        }
        return Optional.empty();
    }
}
