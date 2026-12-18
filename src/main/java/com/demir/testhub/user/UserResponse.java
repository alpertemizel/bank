package com.demir.testhub.user;

import java.time.Instant;

/** Kullanıcının ekrana giden hali. Şifre özeti bilerek yok. */
public record UserResponse(Long id, String username, String displayName, boolean admin, boolean enabled,
                           boolean mustChangePassword, Instant createdAt) {

    static UserResponse from(AppUser user) {
        return new UserResponse(user.getId(), user.getUsername(), user.getDisplayName(), user.isAdmin(),
                user.isEnabled(), user.isMustChangePassword(), user.getCreatedAt());
    }
}
