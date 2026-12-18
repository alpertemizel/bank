package com.demir.testhub.auth;

import com.demir.testhub.user.UserRequests;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Giriş isteklerinin gövdeleri. toString ezilir: şifre loga düşmesin. */
final class AuthRequests {

    private AuthRequests() {
    }

    record Login(@NotBlank @Size(max = 100) String username, @NotBlank @Size(max = 200) String password) {

        @Override
        public String toString() {
            return "Login[****]";
        }
    }

    record Setup(@NotNull @Pattern(regexp = UserRequests.USERNAME, message = UserRequests.USERNAME_MESSAGE) String username,
                 @NotBlank @Size(max = 100) String displayName,
                 @NotBlank @Size(max = 200) String password) {

        @Override
        public String toString() {
            return "Setup[username=" + username + "]";
        }
    }

    record ChangePassword(@NotBlank @Size(max = 200) String currentPassword,
                          @NotBlank @Size(max = 200) String newPassword) {

        @Override
        public String toString() {
            return "ChangePassword[****]";
        }
    }
}
