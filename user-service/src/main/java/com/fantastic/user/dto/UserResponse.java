package com.fantastic.user.dto;

import com.fantastic.user.entity.User;
import com.fantastic.user.entity.UserStatus;

import java.time.Instant;

public record UserResponse(Long id,
                           String username,
                           String email,
                           String displayName,
                           UserStatus status,
                           Instant createdAt,
                           Instant updatedAt,
                           Instant deactivatedAt)
{
    public static UserResponse from(User user)
    {
        return new UserResponse(user.getId(),
                                user.getUsername(),
                                user.getEmail(),
                                user.getDisplayName(),
                                user.getStatus(),
                                user.getCreatedAt(),
                                user.getUpdatedAt(),
                                user.getDeactivatedAt());
    }
}
