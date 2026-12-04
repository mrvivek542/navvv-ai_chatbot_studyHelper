package com.studymind.controller;

import com.studymind.dto.RegisterRequest;
import com.studymind.model.User;
import com.studymind.security.UserSessionResolver;
import com.studymind.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Controller
public class AuthController {

    private final UserService userService;
    private final UserSessionResolver sessionResolver;

    public AuthController(UserService userService, UserSessionResolver sessionResolver) {
        this.userService = userService;
        this.sessionResolver = sessionResolver;
    }

    private boolean isAuthenticated() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
    }

    @GetMapping("/login")
    public String loginPage(@RequestParam(value = "error", required = false) String error,
                            @RequestParam(value = "logout", required = false) String logout,
                            @RequestParam(value = "registered", required = false) String registered,
                            Model model) {
        if (isAuthenticated()) {
            return "redirect:/#live-app";
        }
        if (error != null) {
            model.addAttribute("errorMessage", "Invalid username or password. Please try again.");
        }
        if (logout != null) {
            model.addAttribute("successMessage", "You have been signed out safely.");
        }
        if (registered != null) {
            model.addAttribute("successMessage", "Your student account was created successfully! Please sign in.");
        }
        return "login";
    }

    @GetMapping("/register")
    public String registerPage(Model model) {
        if (isAuthenticated()) {
            return "redirect:/#live-app";
        }
        if (!model.containsAttribute("registerRequest")) {
            model.addAttribute("registerRequest", new RegisterRequest());
        }
        return "register";
    }

    @PostMapping("/register")
    public String handleRegistration(@Valid @ModelAttribute("registerRequest") RegisterRequest request,
                                     BindingResult bindingResult,
                                     Model model) {
        if (isAuthenticated()) {
            return "redirect:/#live-app";
        }

        if (bindingResult.hasErrors()) {
            return "register";
        }

        try {
            userService.registerStudent(request);
            return "redirect:/login?registered=true";
        } catch (IllegalArgumentException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            return "register";
        } catch (Exception ex) {
            model.addAttribute("errorMessage", "An error occurred while creating your account. Please try again.");
            return "register";
        }
    }

    @GetMapping("/api/auth/me")
    @ResponseBody
    public ResponseEntity<?> getCurrentUser(HttpServletRequest request) {
        return sessionResolver.resolveUser(request)
                .map(user -> ResponseEntity.ok((Object) Map.of(
                        "authenticated", true,
                        "id", user.getId(),
                        "username", user.getUsername(),
                        "fullName", user.getFullName(),
                        "email", user.getEmail(),
                        "role", user.getRole()
                )))
                .orElseGet(() -> ResponseEntity.ok((Object) Map.of("authenticated", false)));
    }
}
