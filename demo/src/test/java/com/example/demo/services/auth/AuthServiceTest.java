package com.example.demo.services.auth;

import com.example.demo.entity.User;
import com.example.demo.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String EMAIL = "student@ad.sit.kmutt.ac.th";

    @Mock private UserRepository userRepository;
    @InjectMocks private AuthService authService;

    @Test
    void assignsInitialDisplayNameFromFullNameWithoutCheckingUniqueness() {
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
    }
}
