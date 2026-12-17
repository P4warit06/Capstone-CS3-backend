package com.example.demo.services.auth;

import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.example.demo.entity.User;
import com.example.demo.entity.UserRole;
import com.example.demo.repository.UserInvitationRepository;
import com.example.demo.repository.UserRepository;

@Service
public class AuthService {
    private static final String ALLOWED_DOMAIN = "@ad.sit.kmutt.ac.th";

    private final UserRepository userRepository;
    private final UserInvitationRepository userInvitationRepository;

    public AuthService(UserRepository userRepository, UserInvitationRepository userInvitationRepository) {
        this.userRepository = userRepository;
        this.userInvitationRepository = userInvitationRepository;
    }

    /** Returns the existing user, or creates one from an invitation or as a student on first login. */
    @Transactional
    public User sync(Jwt token) {
        String email = extractEmail(token);
        UserRole invitationRole = userInvitationRepository.findRoleByEmailIgnoreCase(email).orElse(null);
        requireAllowedEmail(email, invitationRole);

        return userRepository.findByEmailIgnoreCase(email)
                .map(user -> {
                    if (invitationRole != null) {
                        user.setRole(invitationRole);
                    }
                    // Backfill for users created before studentId was extracted
                    if (user.getStudentId() == null) {
                        user.setStudentId(extractStudentId(email));
                    }
                    return user;
                })
                .orElseGet(() -> createUser(token, email, invitationRole));
    }

    /** Returns the user without creating one. 404 if /auth/sync was never called. */
    @Transactional(readOnly = true)
    public User getProfile(Jwt token) {
        String email = extractEmail(token);
        UserRole invitationRole = userInvitationRepository.findRoleByEmailIgnoreCase(email).orElse(null);
        requireAllowedEmail(email, invitationRole);
        return userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private User createUser(Jwt token, String email, UserRole invitationRole) {
        String fullName = firstNonBlank(token.getClaimAsString("name"), email.substring(0, email.indexOf('@')));
        String[] parts = fullName.trim().split("\\s+", 2);

        User user = new User();
        user.setEmail(email);
        user.setStudentId(extractStudentId(email));
        user.setDisplayName(truncate(fullName.trim(), 30));
        user.setFirstName(firstNonBlank(token.getClaimAsString("given_name"), parts[0]));
        user.setLastName(firstNonBlank(token.getClaimAsString("family_name"), parts.length > 1 ? parts[1] : ""));
        user.setRole(invitationRole != null ? invitationRole : UserRole.student);

        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Two sync calls at the same time: the other one created the user first
            User existingUser = userRepository.findByEmailIgnoreCase(email).orElseThrow(() -> e);
            if (invitationRole != null) {
                existingUser.setRole(invitationRole);
            }
            return existingUser;
        }
    }

    private static String truncate(String value, int maxCodePoints) {
        int codePointCount = value.codePointCount(0, value.length());
        return codePointCount <= maxCodePoints
                ? value
                : value.substring(0, value.offsetByCodePoints(0, maxCodePoints));
    }

    /** Reads the email identity from a Microsoft v2 ID token. */
    private String extractEmail(Jwt token) {
        // v2 ID tokens put the sign-in name in preferred_username; "email" is often missing
        String email = firstNonBlank(
                token.getClaimAsString("preferred_username"),
                token.getClaimAsString("email"),
                token.getClaimAsString("upn"));

        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A valid email address is required");
        }
        return email.toLowerCase(Locale.ROOT);
    }

    private static void requireAllowedEmail(String email, UserRole invitationRole) {
        if (email.endsWith(ALLOWED_DOMAIN)) {
            return;
        }
        if (invitationRole == null) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only " + ALLOWED_DOMAIN + " accounts or invited email addresses are allowed");
        }
        if (invitationRole == UserRole.student) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Student accounts must use an " + ALLOWED_DOMAIN + " email address");
        }
    }

    /** SIT student emails contain an 11-digit student ID; staff emails are not numeric. */
    private static String extractStudentId(String email) {
        String local = email.substring(0, email.indexOf('@'));
        return local.matches("\\d{11}") ? local : null;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }
}
