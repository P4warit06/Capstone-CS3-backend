package com.example.demo.repository;

import com.example.demo.entity.UserRole;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Repository
public class UserInvitationRepository {

    private final JdbcTemplate jdbcTemplate;

    public UserInvitationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<UserRole> findRoleByEmailIgnoreCase(String email) {
        List<String> roles = jdbcTemplate.query(
                "SELECT role FROM users_invitations WHERE LOWER(email) = LOWER(?)",
                (resultSet, rowNumber) -> resultSet.getString("role"),
                email);

        if (roles.size() > 1) {
            throw new IllegalStateException("Multiple invitations found for email: " + email);
        }
        if (roles.isEmpty()) {
            return Optional.empty();
        }

        String role = roles.get(0);
        if (role == null || role.isBlank()) {
            throw new IllegalStateException("Missing role in users_invitations for email: " + email);
        }
        try {
            return Optional.of(UserRole.valueOf(role.trim().toLowerCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Invalid role in users_invitations for email: " + email, ex);
        }
    }
}
