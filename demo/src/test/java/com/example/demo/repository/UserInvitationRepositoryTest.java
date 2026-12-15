package com.example.demo.repository;

import com.example.demo.entity.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserInvitationRepositoryTest {

    @Test
    void findsInvitationRoleByEmailIgnoringCase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:user-invitation-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("""
                CREATE TABLE users_invitations (
                    user_invite_id BIGINT PRIMARY KEY,
                    email VARCHAR(255) NOT NULL,
                    role VARCHAR(20) NOT NULL
                )
                """);
        jdbcTemplate.update(
                "INSERT INTO users_invitations (user_invite_id, email, role) VALUES (?, ?, ?)",
                1L,
                "staff@example.com",
                "STAFF");

        UserInvitationRepository repository = new UserInvitationRepository(jdbcTemplate);

        assertEquals(UserRole.staff, repository.findRoleByEmailIgnoreCase("STAFF@example.com").orElseThrow());
        assertTrue(repository.findRoleByEmailIgnoreCase("missing@example.com").isEmpty());
    }
}
