package com.demir.testhub.access;

import com.demir.testhub.user.AppUser;
import org.springframework.security.core.AuthenticatedPrincipal;

import java.io.Serializable;
import java.time.Instant;

/**
 * İsteği atan kullanıcı. Oturumda (session) durur ama her istekte veritabanından tazelenir (bkz. AccountFilter):
 * kapatılan ya da yetkisi alınan kullanıcı, oturumu açık olsa bile bir sonraki isteğinde bunu görür.
 *
 * @param passwordChangedAt oturum açıldığındaki değer; veritabanındakinden farklıysa oturum geçersizdir
 * @param tokenName         istek bir erişim anahtarıyla geldiyse anahtarın adı; tarayıcı oturumunda null
 */
public record SignedInUser(Long id, String username, String displayName, boolean admin, boolean mustChangePassword,
                           Instant passwordChangedAt, String tokenName) implements AuthenticatedPrincipal, Serializable {

    public static SignedInUser of(AppUser user, String tokenName) {
        return new SignedInUser(user.getId(), user.getUsername(), user.getDisplayName(), user.isAdmin(),
                user.isMustChangePassword(), user.getPasswordChangedAt(), tokenName);
    }

    public boolean viaToken() {
        return tokenName != null;
    }

    /** Denetim kaydında görünen ad: "ayse" ya da "ayse · gitlab-ci". */
    @Override
    public String getName() {
        return viaToken() ? username + " · " + tokenName : username;
    }
}
