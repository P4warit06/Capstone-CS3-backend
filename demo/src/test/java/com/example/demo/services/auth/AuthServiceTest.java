package com.example.demo.services.auth;

import com.example.demo.entity.User;
import com.example.demo.entity.UserRole;
import com.example.demo.repository.UserInvitationRepository;
import com.example.demo.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String EMAIL = "student@ad.sit.kmutt.ac.th";

    @Mock private UserRepository userRepository;
    @Mock private UserInvitationRepository userInvitationRepository;
    @InjectMocks private AuthService authService;

    @Test
    void assignsInitialDisplayNameFromFullNameWithoutCheckingUniqueness() {
        when(userInvitationRepository.findRoleByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
        when(userRepository.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Jwt token = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("preferred_username", EMAIL)
                .claim("name", "Same Name")
                .claim("given_name", "Same")
                .claim("family_name", "Name")
                .build();

        User user = authService.sync(token);

        assertEquals("Same Name", user.getDisplayName());
        assertEquals(UserRole.student, user.getRole());
    }

    @Test
    void createsInvitedPersonalAccountWithInvitationRole() {
        String email = "staff@outlook.com";
        when(userInvitationRepository.findRoleByEmailIgnoreCase(email)).thenReturn(Optional.of(UserRole.staff));
        when(userRepository.findByEmailIgnoreCase(email)).thenReturn(Optional.empty());
        when(userRepository.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        User user = authService.sync(token(email));

        assertEquals(email, user.getEmail());
        assertEquals(UserRole.staff, user.getRole());
    }

    @Test
    void rejectsPersonalAccountWithoutInvitation() {
        String email = "person@outlook.com";
        when(userInvitationRepository.findRoleByEmailIgnoreCase(email)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> authService.sync(token(email)));

        assertEquals(403, exception.getStatusCode().value());
        verify(userRepository, never()).saveAndFlush(any(User.class));
    }

    @Test
    void rejectsPersonalAccountInvitedAsStudent() {
        String email = "student@outlook.com";
        when(userInvitationRepository.findRoleByEmailIgnoreCase(email)).thenReturn(Optional.of(UserRole.student));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> authService.sync(token(email)));

        assertEquals(403, exception.getStatusCode().value());
        verify(userRepository, never()).saveAndFlush(any(User.class));
    }

    private static Jwt token(String email) {
        return Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("preferred_username", email)
                .claim("name", "Test User")
                .build();
    }
}
