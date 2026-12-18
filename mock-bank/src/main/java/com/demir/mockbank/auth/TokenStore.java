package com.demir.mockbank.auth;

import com.demir.mockbank.MockBankProperties;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Verilen access token'ları ve bitiş zamanlarını bellekte tutar.
 *
 * Gerçek bir yetkilendirme sunucusu genelde imzalı JWT verir; burada rastgele bir metin yeterli:
 * token'ı yalnızca bu uygulama doğruluyor.
 *
 * /admin/reset token'ları SİLMEZ: TestHub token'ı önbelleğe alır (süresi bitene kadar tekrar kullanır).
 * Sıfırlamadan sonra o token geçersiz olsaydı, TestHub'ın bir sonraki çalıştırması 401 alırdı.
 */
@Component
public class TokenStore {

    // SecureRandom: tahmin edilemeyen rastgele sayı üretir (java.util.Random tahmin edilebilir; token için olmaz).
    private final SecureRandom random = new SecureRandom();
    // ConcurrentHashMap: aynı anda gelen birden çok istek güvenle okuyup yazabilir.
    private final Map<String, Instant> tokens = new ConcurrentHashMap<>();
    private final MockBankProperties properties;
    private final Clock clock;

    public TokenStore(MockBankProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /** Yeni bir token üretir ve ömrü kadar geçerli sayar. */
    public String issue() {
        Instant now = clock.instant();
        // Süresi dolmuş token'ları temizle; yoksa harita uygulama açık kaldıkça büyür.
        tokens.values().removeIf(expiresAt -> !now.isBefore(expiresAt));

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        // URL-safe Base64: token'da "+" ve "/" olmasın, başlıklarda ve loglarda sorun çıkarmasın.
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.put(token, now.plus(properties.tokenLifetime()));
        return token;
    }

    /** Token bilinen ve süresi dolmamış bir token mı? */
    public boolean isValid(String token) {
        Instant expiresAt = tokens.get(token);
        return expiresAt != null && clock.instant().isBefore(expiresAt);
    }

    public long lifetimeSeconds() {
        return properties.tokenLifetime().toSeconds();
    }
}
