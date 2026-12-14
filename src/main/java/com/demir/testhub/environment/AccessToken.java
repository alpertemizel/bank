package com.demir.testhub.environment;

import java.time.Instant;

/**
 * Token sunucusundan alınan OAuth2 access token.
 *
 * @param value     token'ın kendisi (düz metin). Yalnızca istek başlığına konur; API yanıtına ve log'a yazılmaz.
 * @param expiresIn sunucunun bildirdiği ömür (saniye); bildirmediyse null
 * @param scope     sunucunun verdiği yetkiler; bildirmediyse null
 * @param refreshAt bu andan sonra önbellekteki token kullanılmaz, yenisi alınır
 */
public record AccessToken(String value, Long expiresIn, String scope, Instant refreshAt) {

    // Token düz metin; record'un otomatik toString()'i loglara sızdırmasın.
    @Override
    public String toString() {
        return "AccessToken[value=****, expiresIn=" + expiresIn + ", scope=" + scope + "]";
    }
}
