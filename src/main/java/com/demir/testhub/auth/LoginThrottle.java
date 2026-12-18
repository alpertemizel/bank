package com.demir.testhub.auth;

import com.demir.testhub.common.TooManyRequestsException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Şifre denemelerini yavaşlatır: aynı kullanıcı adı + adres çifti 10 dakikada en fazla 5 kez yanlış deneyebilir.
 *
 * Adres neden anahtarın parçası? Yalnızca kullanıcı adına baksaydık, herhangi biri bilerek yanlış deneyip başkasının
 * girişini engelleyebilirdi.
 *
 * Deneme, şifreye bakılmadan ÖNCE sayılır: aynı anda gönderilen yüz istek de beşten sonra durur. Bellekte tutulur;
 * uygulama yeniden başlayınca sıfırlanması sorun değil.
 */
@Component
class LoginThrottle {

    static final int MAX_ATTEMPTS = 5;
    static final Duration WINDOW = Duration.ofMinutes(10);
    private static final int MAX_ENTRIES = 10_000;

    private record Attempts(int count, Instant until) {
    }

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();

    void attempt(String key) {
        Instant now = Instant.now();
        if (attempts.size() > MAX_ENTRIES) {
            // Rastgele adlarla belleği doldurma denemesine karşı: süresi dolanlar atılır.
            attempts.values().removeIf(a -> a.until().isBefore(now));
        }
        // compute: aynı anahtar için atomik (iki istek aynı anda gelse de ikisi de sayılır).
        Attempts current = attempts.compute(key, (k, old) -> old == null || old.until().isBefore(now)
                ? new Attempts(1, now.plus(WINDOW)) : new Attempts(old.count() + 1, old.until()));
        if (current.count() > MAX_ATTEMPTS) {
            long minutes = Duration.between(now, current.until()).toMinutes() + 1;
            throw new TooManyRequestsException("Çok fazla hatalı deneme. " + minutes + " dakika sonra tekrar deneyin.");
        }
    }

    void succeeded(String key) {
        attempts.remove(key);
    }
}
