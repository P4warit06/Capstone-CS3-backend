package com.example.demo.controllers;

import com.example.demo.dtos.DisplayNameRequestDto;
import com.example.demo.dtos.UserDto;
import com.example.demo.entity.User;
import com.example.demo.services.users.UsersService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import java.util.Map;

@RestController
@RequestMapping("/v1/users")
@RequiredArgsConstructor
public class UsersController {

    private final UsersService usersService;

    @GetMapping("/me")
    public UserDto getMe(@AuthenticationPrincipal Jwt token) {
        return UserDto.from(usersService.getUser(getUserId(token)));
    }

    @PutMapping("/me/display-name")
    public UserDto updateDisplayName(
            @AuthenticationPrincipal Jwt token,
            @RequestBody(required = false) DisplayNameRequestDto request) {
        String displayName = request == null ? null : request.displayName();
        User user = usersService.updateDisplayName(getUserId(token), displayName);
        return UserDto.from(user);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleMalformedRequestBody() {
        return ResponseEntity.badRequest()
                .body(Map.of("message", "Request body must contain a string displayName"));
    }

    private static Integer getUserId(Jwt token) {
        Number userId = token == null ? null : token.getClaim("userId");
        if (userId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A valid backend token is required");
        }
        return userId.intValue();
    }
}
