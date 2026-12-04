package com.studymind.service;

import com.studymind.dto.RegisterRequest;
import com.studymind.model.User;
import com.studymind.repository.UserRepository;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class UserService {

    private static final Logger logger = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.security.admin-password:${APP_ADMIN_PASSWORD:}}")
    private String defaultAdminPassword;

    @Value("${app.security.user-password:${APP_USER_PASSWORD:}}")
    private String defaultStudentPassword;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public User registerStudent(RegisterRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Registration request cannot be null");
        }

        String username = request.getUsername().trim();
        String email = request.getEmail().trim().toLowerCase();

        if (userRepository.existsByUsername(username)) {
            throw new IllegalArgumentException("Username '" + username + "' is already taken.");
        }
        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("An account with email '" + email + "' already exists.");
        }

        String encodedPassword = passwordEncoder.encode(request.getPassword());
        User user = new User(email, username, encodedPassword, request.getFullName().trim(), "ROLE_STUDENT");
        return userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public Optional<User> findByUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            return Optional.empty();
        }
        return userRepository.findByUsername(username.trim());
    }

    @Transactional(readOnly = true)
    public Optional<User> findByEmail(String email) {
        if (email == null || email.trim().isEmpty()) {
            return Optional.empty();
        }
        return userRepository.findByEmail(email.trim().toLowerCase());
    }

    @Transactional(readOnly = true)
    public Optional<User> findById(Long id) {
        return userRepository.findById(id);
    }

    @PostConstruct
    @Transactional
    public void seedInitialUsersIfEmpty() {
        if (userRepository.count() > 0) {
            return;
        }

        boolean seededAny = false;
        if (defaultAdminPassword != null && !defaultAdminPassword.isBlank()) {
            User admin = new User(
                    "admin@studymind.ai",
                    "admin",
                    passwordEncoder.encode(defaultAdminPassword.trim()),
                    "System Administrator",
                    "ROLE_ADMIN"
            );
            userRepository.save(admin);
            seededAny = true;
        }

        if (defaultStudentPassword != null && !defaultStudentPassword.isBlank()) {
            User student = new User(
                    "student@studymind.ai",
                    "student",
                    passwordEncoder.encode(defaultStudentPassword.trim()),
                    "Student Demo",
                    "ROLE_STUDENT"
            );
            userRepository.save(student);
            seededAny = true;
        }

        if (seededAny) {
            logger.info("Initial seed accounts created from environment configuration.");
        } else {
            logger.info("No seed account passwords configured (APP_ADMIN_PASSWORD / APP_USER_PASSWORD). Skipping default seeding.");
        }
    }
}
