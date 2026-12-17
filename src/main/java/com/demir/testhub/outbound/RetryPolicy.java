package com.demir.testhub.outbound;

import com.demir.testhub.common.BadRequestException;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Set;

/**
 * Tekrar deneme (retry) kuralları (Faz 4a). Kuralların kendisi burada; tekrar deneme döngüsü testrun.RequestAttempts.
 *
 * Neyi tekrar deneriz? Yalnızca GEÇİCİ olabilecek hataları:
 * - hiç yanıt alınamadı (bağlantı hatası, zaman aşımı),
 * - 429 Too Many Requests (sunucu "yavaşla" diyor),
 * - 502 / 503 / 504 (aradaki ağ geçidi ya da sunucu şu an hazır değil).
 * 400, 404, 500 gibi yanıtlar tekrar denenmez: aynı istek büyük olasılıkla aynı sonucu verir.
 *
 * Hangi isteklerde? Yalnızca GÜVENLİ metodlarda (GET, HEAD, OPTIONS). HTTP standardında bunlar sunucudaki veriyi
 * değiştirmez; iki kez göndermek zarar vermez. POST bir ödeme isteği zaman aşımına uğradığında banka işlemi yapmış
 * olabilir; isteği yeniden göndermek çift ödeme demektir. (PUT ve DELETE standarda göre "idempotent", yani tekrarı
 * aynı sonucu verir; ama banka API'lerinde buna her zaman güvenilemediği için onları da dışarıda bırakıyoruz.)
 */
public final class RetryPolicy {

    /** Bir test en fazla kaç kez YENİDEN denenebilir (ilk gönderim hariç). */
    public static final int MAX_RETRIES = 3;

    public static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private static final Set<Integer> RETRYABLE_STATUSES = Set.of(429, 502, 503, 504);

    private RetryPolicy() {
    }

    public static boolean isSafe(String method) {
        return method != null && SAFE_METHODS.contains(method.toUpperCase(Locale.ROOT));
    }

    /**
     * Kaydedilecek tekrar deneme sayısı. Gönderilmediyse 0.
     *
     * @param method normalleştirilmiş method ("GET")
     * @throws BadRequestException sayı aralık dışında ya da method güvenli değilse (400)
     */
    public static int checkRetryAttempts(String method, Integer requested) {
        int retries = requested == null ? 0 : requested;
        if (retries < 0 || retries > MAX_RETRIES) {
            throw new BadRequestException("Tekrar deneme sayısı 0 ile " + MAX_RETRIES + " arasında olmalı");
        }
        if (retries > 0 && !isSafe(method)) {
            throw new BadRequestException("Tekrar deneme yalnızca GET, HEAD ve OPTIONS isteklerinde açılabilir. "
                    + method + " isteği yeniden gönderilirse işlem iki kez yapılabilir (ör. çift ödeme).");
        }
        return retries;
    }

    /** Bu durum kodu geçici bir sorunu mu gösteriyor (tekrar denemeye değer mi)? */
    public static boolean isRetryableStatus(int status) {
        return RETRYABLE_STATUSES.contains(status);
    }

    /**
     * n. tekrardan önce beklenecek süre: base, 2×base, 4×base... ("üstel geri çekilme", exponential backoff).
     * Sunucu zaten zorlanıyorsa her seferinde biraz daha uzun beklemek ona toparlanma fırsatı verir.
     *
     * @param retryNumber 1'den başlar (1. tekrar, 2. tekrar...)
     */
    public static Duration backoff(Duration base, int retryNumber) {
        return base.multipliedBy(1L << (retryNumber - 1));
    }

    /**
     * Retry-After başlığı: sunucunun "şu kadar sonra tekrar dene" demesi. İki biçimi olabilir:
     * saniye ("120") ya da HTTP tarihi ("Wed, 21 Oct 2026 07:28:00 GMT").
     *
     * @return beklenecek süre (geçmiş bir tarihse sıfır); başlık yoksa ya da anlaşılmıyorsa null
     */
    public static Duration retryAfter(String header, Instant now) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String value = header.trim();
        if (value.chars().allMatch(Character::isDigit)) {
            // Çok büyük bir sayı long'a sığmayabilir; zaten üst sınırımızı aşar.
            if (value.length() > 9) {
                return Duration.ofSeconds(999_999_999);
            }
            return Duration.ofSeconds(Long.parseLong(value));
        }
        try {
            Instant at = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            Duration wait = Duration.between(now, at);
            return wait.isNegative() ? Duration.ZERO : wait;
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
