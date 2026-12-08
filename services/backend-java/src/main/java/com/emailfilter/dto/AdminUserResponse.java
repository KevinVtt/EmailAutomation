package com.emailfilter.dto;

import com.emailfilter.model.User;
import com.emailfilter.model.UserRole;
import com.emailfilter.model.UserStatus;

import java.time.Instant;
import java.util.UUID;

public record AdminUserResponse(
        UUID id,
        String email,
        String name,
        String avatarUrl,
        String provider,
        UserRole role,
        Boolean active,
        UserStatus status,
        String requestMessage,
        boolean isSuperAdmin,
        Instant createdAt) {

    public static AdminUserResponse from(User user, String superadminEmail) {
        boolean superAdmin = superadminEmail != null && !superadminEmail.isBlank()
                && superadminEmail.equalsIgnoreCase(user.getEmail());
        return new AdminUserResponse(
                user.getId(),
                user.getEmail(),
                user.getName(),
                user.getAvatarUrl(),
                user.getProvider(),
                user.getRole(),
                user.getActive(),
                user.getStatus(),
                user.getRequestMessage(),
                superAdmin,
                user.getCreatedAt());
    }
}
