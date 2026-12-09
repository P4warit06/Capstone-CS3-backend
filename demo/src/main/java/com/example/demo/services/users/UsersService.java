package com.example.demo.services.users;

import com.example.demo.entity.User;
import com.example.demo.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UsersService {

    private static final int MIN_DISPLAY_NAME_LENGTH = 3;
    private static final int MAX_DISPLAY_NAME_LENGTH = 30;

    private final UserRepository userRepository;

    public UsersService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public User getUser(Integer userId) {
        return findUser(userId);
    }

    @Transactional
    public User updateDisplayName(Integer userId, String requestedDisplayName) {
        if (requestedDisplayName == null) {
            throw invalidDisplayName();
        }

        String displayName = requestedDisplayName.strip();
        int length = displayName.codePointCount(0, displayName.length());
        if (length < MIN_DISPLAY_NAME_LENGTH || length > MAX_DISPLAY_NAME_LENGTH) {
            throw invalidDisplayName();
        }

        User user = findUser(userId);
        user.setDisplayName(displayName);
        return userRepository.saveAndFlush(user);
    }

    private User findUser(Integer userId) {
        if (userId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A valid backend token is required");
        }
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private static ResponseStatusException invalidDisplayName() {
        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Display name must be between 3 and 30 characters and cannot be blank");
    }

}
