package com.demir.testhub;

import com.demir.testhub.access.SignedInUser;
import com.demir.testhub.user.AppUser;
import com.demir.testhub.user.AppUserRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

/**
 * Testlerde "bu isteği kim atıyor?". Kullanıcı gerçekten veritabanında olmalı: AccountFilter her istekte oradan okur.
 *
 * Şifre özeti geçersiz bir metin; bu kullanıcılarla şifreyle giriş yapılamaz (giriş testleri kendi kullanıcısını kurar).
 */
public final class TestUsers {

    /** TestcontainersConfiguration'ı kullanan testlerde, aksi söylenmedikçe bütün istekleri bu sistem yöneticisi atar. */
    public static final String ADMIN = "test-admin";

    private TestUsers() {
    }

    public static AppUser find(AppUserRepository users, String username, boolean admin) {
        return users.findByUsername(username).orElseGet(() ->
                users.save(new AppUser(username, username, admin, "{noop}kapali", false)));
    }

    /** İsteği bu kullanıcı atmış gibi yapar: mvc.get().uri(...).with(TestUsers.as(user)) */
    public static RequestPostProcessor as(AppUser user) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                SignedInUser.of(user, null), null, List.of()));
    }
}
