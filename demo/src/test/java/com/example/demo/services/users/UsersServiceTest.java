package com.example.demo.services.users;

import com.example.demo.entity.User;
import com.example.demo.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UsersServiceTest {

    @Mock private UserRepository userRepository;
    @InjectMocks private UsersService usersService;

    private User user;

    @BeforeEach
    void setUp() {
        user = new User();
        user.setId(7);
        user.setDisplayName("Old Name");
    }

    @Test
    void setsAndTrimsDisplayName() {
        when(userRepository.findById(7)).thenReturn(Optional.of(user));
        when(userRepository.saveAndFlush(user)).thenReturn(user);

        User result = usersService.updateDisplayName(7, "  New Name  ");

        assertEquals("New Name", result.getDisplayName());
        verify(userRepository).saveAndFlush(user);
    }

    @Test
    void allowsKeepingOwnNameWithoutTreatingItAsDuplicate() {
        when(userRepository.findById(7)).thenReturn(Optional.of(user));
        when(userRepository.saveAndFlush(user)).thenReturn(user);

        assertEquals("Old Name", usersService.updateDisplayName(7, "Old Name").getDisplayName());
    }

    @Test
    void rejectsBlankAndNamesOutsideAllowedLength() {
        for (String invalid : new String[] {null, "", "  ", "ab", "a".repeat(31)}) {
            ResponseStatusException exception = assertThrows(
                    ResponseStatusException.class, () -> usersService.updateDisplayName(7, invalid));
            assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        }
        verifyNoInteractions(userRepository);
    }

    @Test
    void allowsNameAlreadyUsedByAnotherUser() {
        when(userRepository.findById(7)).thenReturn(Optional.of(user));
        when(userRepository.saveAndFlush(user)).thenReturn(user);

        assertEquals("Taken", usersService.updateDisplayName(7, "Taken").getDisplayName());
    }

    @Test
    void rejectsMissingUser() {
        when(userRepository.findById(8)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> usersService.getUser(8));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }
}
