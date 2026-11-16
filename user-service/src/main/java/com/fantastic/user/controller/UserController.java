package com.fantastic.user.controller;

import com.fantastic.user.dto.UserRegistrationRequest;
import com.fantastic.user.dto.UserResponse;
import com.fantastic.user.entity.User;
import com.fantastic.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
public class UserController
{
    private final UserService userService;

    public UserController(UserService userService)
    {
        this.userService = userService;
    }

    @PostMapping
    public ResponseEntity<UserResponse> registerUser(@Valid
                                                     @RequestBody
                                                     UserRegistrationRequest request)
    {
        User user = userService.registerUser(request.username(),
                                             request.email(),
                                             request.displayName());

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(UserResponse.from(user));
    }

    @GetMapping("/{id}")
    public UserResponse getUserById(@PathVariable Long id)
    {
        return UserResponse.from(userService.getUserById(id));
    }

    @GetMapping("/me")
    public UserResponse getCurrentUser(@RequestHeader("X-User-Id") Long userId)
    {
        return UserResponse.from(userService.getUserById(userId));
    }

    @PatchMapping("/{id}/deactivate")
    public UserResponse deactivateUser(@PathVariable Long id)
    {
        return UserResponse.from(userService.deactivateUser(id));
    }
}
