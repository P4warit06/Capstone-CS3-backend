package com.example.demo.controllers;

import com.example.demo.dtos.DisplayNameRequestDto;
import com.example.demo.dtos.UserDto;
import com.example.demo.entity.User;
import com.example.demo.entity.UserRole;
import com.example.demo.services.users.UsersService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UsersControllerTest {

    @Mock private UsersService usersService;
    @InjectMocks private UsersController usersController;

    @Test
    void getsCurrentProfileUsingBackendTokenUserId() {
        User user = user();
        when(usersService.getUser(7)).thenReturn(user);

        UserDto response = usersController.getMe(token(7));

        assertEquals(7, response.getUserId());
        assertEquals("Current Name", response.getDisplayName());
        verify(usersService).getUser(7);
    }

    @Test
    void updatesCurrentDisplayNameUsingBackendTokenUserId() {
        User user = user();
        user.setDisplayName("Changed Name");
        when(usersService.updateDisplayName(7, "Changed Name")).thenReturn(user);

        UserDto response = usersController.updateDisplayName(token(7), new DisplayNameRequestDto("Changed Name"));

        assertEquals("Changed Name", response.getDisplayName());
        verify(usersService).updateDisplayName(7, "Changed Name");
    }

    @Test
    void rejectsTokenWithoutBackendUserId() {
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> usersController.getMe(Jwt.withTokenValue("token")
                        .header("alg", "none")
                        .claim("sub", "no-user-id")
                        .build()));

        assertEquals(401, exception.getStatusCode().value());
    }

    private static Jwt token(int userId) {
        return Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("userId", userId)
                .build();
    }

    private static User user() {
        User user = new User();
        user.setId(7);
        user.setEmail("student@ad.sit.kmutt.ac.th");
        user.setFirstName("First");
        user.setLastName("Last");
        user.setDisplayName("Current Name");
        user.setRole(UserRole.student);
        return user;
    }
}
