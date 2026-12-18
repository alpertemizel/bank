package com.demir.testhub.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Kullanıcı yönetimi isteklerinin gövdeleri. Şifre içerenlerde toString ezilir: değer yanlışlıkla loga düşmesin. */
public final class UserRequests {

    /** Harfle/rakamla başlar; harf, rakam, nokta, tire, alt çizgi. Türkçe karakter yok. Küçük harfe çevrilir. */
    public static final String USERNAME = "[A-Za-z0-9][A-Za-z0-9._-]{2,49}";
    public static final String USERNAME_MESSAGE =
            "Kullanıcı adı 3-50 karakter olmalı; yalnızca a-z, 0-9, nokta, tire ve alt çizgi içerebilir";

    private UserRequests() {
    }

    public record Create(@NotNull @Pattern(regexp = USERNAME, message = USERNAME_MESSAGE) String username,
                         @NotBlank @Size(max = 100) String displayName,
                         @NotBlank @Size(max = 200) String password,
                         @NotNull Boolean admin) {

        @Override
        public String toString() {
            return "Create[username=" + username + "]";
        }
    }

    public record Update(@NotBlank @Size(max = 100) String displayName, @NotNull Boolean admin,
                         @NotNull Boolean enabled) {
    }

    public record ResetPassword(@NotBlank @Size(max = 200) String password) {

        @Override
        public String toString() {
            return "ResetPassword[****]";
        }
    }
}
