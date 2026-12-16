package com.demir.testhub.variable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * {{fn.ad(argümanlar)}} ile çağrılabilen fonksiyonlar. Yalnızca buradaki liste çalışır ("allowlist"): kullanıcı
 * kendi kodunu (JavaScript vb.) yazamaz. Böylece bir test, sunucuda istenmeyen bir şey çalıştıramaz.
 * Sentetik test verisi üretmek için:
 *
 *   fn.uuid()               rastgele UUID (idempotency anahtarı, istek kimliği)          metin
 *   fn.timestamp()          şu an, epoch milisaniye                                       sayı
 *   fn.isoTimestamp()       şu an, ISO-8601 (2026-12-16T10:15:30.123Z)                    metin
 *   fn.randomInt()          0–999999 arası rastgele tamsayı                                sayı
 *   fn.randomInt(1, 100)    1 ile 100 arası (ikisi dahil)                                  sayı
 *   fn.randomDigits(10)     10 haneli rakam dizisi; başı 0 olabilir (sentetik hesap no)    metin
 *   fn.randomString(8)      8 karakterlik harf+rakam                                       metin
 *   fn.date()               bugünün tarihi, 2026-12-16 (sunucunun saat diliminde)          metin
 *   fn.date(-1)             dün; fn.date(30) otuz gün sonra (valör tarihi gibi)            metin
 *
 * Eski yazım: {{$uuid}}, {{$timestamp}}, {{$isoTimestamp}}, {{$randomInt}}. Hep METİN döner (Faz 2 öncesi
 * davranış); yeni testlerde fn.* tercih edilmeli.
 */
public final class Functions {

    private static final String ALPHANUMERIC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    // fn.randomInt sınırları. JavaScript'in hatasız gösterebildiği en büyük tamsayı ~9 * 10^15; bunun altında
    // kalınca ekranda (tarayıcıda) da sayı bozulmadan görünür.
    private static final long MAX_ABS_INT = 1_000_000_000_000_000L;
    private static final int MAX_DIGITS = 32;
    private static final int MAX_STRING = 256;
    private static final int MAX_DAYS = 36_500;

    // Fonksiyon adı → alabileceği argüman sayıları. Map.of sırasız; mesajlarda sıralı göstermek için NAMES var.
    private static final Map<String, List<Integer>> ARITY = Map.of(
            "uuid", List.of(0),
            "timestamp", List.of(0),
            "isoTimestamp", List.of(0),
            "randomInt", List.of(0, 2),
            "randomDigits", List.of(1),
            "randomString", List.of(1),
            "date", List.of(0, 1));
    private static final String NAMES =
            "uuid(), timestamp(), isoTimestamp(), randomInt(min, max), randomDigits(n), randomString(n), date(gün)";

    private static final List<String> LEGACY = List.of("$uuid", "$timestamp", "$isoTimestamp", "$randomInt");

    private Functions() {
    }

    /** Ad ve argümanlar geçerli mi? Geçerliyse null, değilse nedeni. Kaydederken ve çalıştırırken kullanılır. */
    static String check(String name, List<Long> args) {
        List<Integer> arity = ARITY.get(name);
        if (arity == null) {
            return "bilinmeyen fonksiyon '" + name + "'. Kullanılabilenler: " + NAMES;
        }
        if (!arity.contains(args.size())) {
            return name + " " + arity.stream().map(String::valueOf).reduce((a, b) -> a + " ya da " + b).orElse("")
                    + " argüman alır";
        }
        return switch (name) {
            case "randomInt" -> args.isEmpty() ? null
                    : Math.abs(args.get(0)) > MAX_ABS_INT || Math.abs(args.get(1)) > MAX_ABS_INT
                    ? "sınırlar en fazla ±" + MAX_ABS_INT + " olabilir"
                    : args.get(0) > args.get(1) ? "en küçük değer en büyükten büyük olamaz" : null;
            case "randomDigits" -> between(args.get(0), 1, MAX_DIGITS, "hane sayısı");
            case "randomString" -> between(args.get(0), 1, MAX_STRING, "uzunluk");
            case "date" -> args.isEmpty() ? null : between(args.get(0), -MAX_DAYS, MAX_DAYS, "gün farkı");
            default -> null;
        };
    }

    /** Fonksiyonu çalıştırır. Önce check() ile denetlenmiş olmalı (VariableRef.parse bunu yapar). */
    static TypedValue call(String name, List<Long> args) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return switch (name) {
            case "uuid" -> TypedValue.text(UUID.randomUUID().toString());
            case "timestamp" -> TypedValue.number(String.valueOf(System.currentTimeMillis()));
            case "isoTimestamp" -> TypedValue.text(Instant.now().toString());
            case "randomInt" -> TypedValue.number(String.valueOf(args.isEmpty()
                    ? random.nextInt(1_000_000)
                    // nextLong(a, b) b'yi dahil etmez; "ikisi dahil" için b + 1.
                    : random.nextLong(args.get(0), args.get(1) + 1)));
            case "randomDigits" -> TypedValue.text(randomChars("0123456789", args.get(0).intValue(), random));
            case "randomString" -> TypedValue.text(randomChars(ALPHANUMERIC, args.get(0).intValue(), random));
            case "date" -> TypedValue.text(LocalDate.now().plusDays(args.isEmpty() ? 0 : args.get(0)).toString());
            default -> throw new IllegalArgumentException("Bilinmeyen fonksiyon: " + name);
        };
    }

    static boolean isLegacy(String name) {
        return LEGACY.contains(name);
    }

    static String legacyNames() {
        return String.join(", ", LEGACY);
    }

    /** Eski {{$uuid}} yazımı. Faz 2 öncesiyle aynı sonuç: hepsi metin. */
    static TypedValue legacy(String name) {
        return switch (name) {
            case "$uuid" -> TypedValue.text(UUID.randomUUID().toString());
            case "$timestamp" -> TypedValue.text(String.valueOf(System.currentTimeMillis()));
            case "$isoTimestamp" -> TypedValue.text(Instant.now().toString());
            case "$randomInt" -> TypedValue.text(String.valueOf(ThreadLocalRandom.current().nextInt(1_000_000)));
            default -> null;
        };
    }

    private static String between(long value, long min, long max, String what) {
        return value < min || value > max ? what + " " + min + " ile " + max + " arasında olmalı" : null;
    }

    private static String randomChars(String alphabet, int length, ThreadLocalRandom random) {
        StringBuilder result = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            result.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return result.toString();
    }
}
