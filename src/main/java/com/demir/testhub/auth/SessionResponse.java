package com.demir.testhub.auth;

import com.demir.testhub.access.ProjectRole;

import java.util.Map;

/**
 * Ekranın açılışta sorduğu "kimim, ne yapabilirim?" sorusunun yanıtı.
 *
 * @param setupRequired henüz hiç kullanıcı yok; ekran "ilk yöneticiyi oluştur" formunu gösterir
 * @param user          giriş yapılmamışsa null
 */
public record SessionResponse(boolean setupRequired, User user) {

    /** @param roles API numarası → rol. Ekran düğmeleri buna göre gizler; asıl denetim her istekte sunucudadır. */
    public record User(Long id, String username, String displayName, boolean admin, boolean mustChangePassword,
                       Map<Long, ProjectRole> roles) {
    }
}
