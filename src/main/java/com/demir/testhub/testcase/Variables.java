package com.demir.testhub.testcase;

import com.demir.testhub.common.BadRequestException;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {{degisken}} yer tutucularını (placeholder) değerleriyle değiştirir.
 *
 * Değişkenler test case'in değer alanlarında kullanılabilir: path parametresi değeri, query değeri,
 * başlık değeri, gövde ve doğrulamanın beklenen değeri. Path şablonunun kendisinde değil
 * ({paymentId} zaten path parametresi).
 *
 * Değerler çalıştırma anında gelir: kullanıcının girdiği değişkenler ya da önceki adımlardan
 * çekilen (extraction) değerler. Bir de her seferinde yeni değer üreten hazır değişkenler var;
 * sentetik test verisi için (ör. her ödemede farklı idempotency anahtarı):
 *   {{$uuid}}          rastgele UUID
 *   {{$timestamp}}     şu anki zaman, epoch milisaniye
 *   {{$isoTimestamp}}  şu anki zaman, ISO-8601 (2026-12-12T10:15:30Z)
 *   {{$randomInt}}     0–999999 arası rastgele sayı
 *
 * Veri seti değişkenleri (V18): {{data.amount}} gibi "data." ile başlayan adlar senaryoya bağlı veri setinin
 * o anki satırından gelir (her satır bir iterasyon). Kullanıcı bunları varsayılan olarak kaydedemez, bir
 * testin yanıtından da çekemez (çekilen değişkenin adında nokta olamaz); böylece satırdaki değer ezilmez.
 */
public final class Variables {

    /** Değişken adı kuralı: harf veya _ ile başlar; harf, rakam, _ içerir. */
    public static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");

    /** Veri seti sütununa başvuran değişkenlerin ön eki: {{data.amount}} → "amount" sütunu. */
    public static final String DATA_PREFIX = "data.";

    /** "data." + sütun adı (sütun adı da NAME kuralına uyar). */
    public static final Pattern DATA_NAME = Pattern.compile("data\\.[A-Za-z_][A-Za-z0-9_]{0,63}");

    // {{ ad }} — kenarlardaki boşluklara izin var. "$" ile başlayanlar hazır değişkenler, "data." ile başlayanlar
    // veri seti sütunları. "|" düzenli ifadede "ya da" demek: ya düz ad ya da data.ad.
    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{\\{\\s*(\\$?[A-Za-z_][A-Za-z0-9_]*|data\\.[A-Za-z_][A-Za-z0-9_]*)\\s*}}");

    // Değeri yalnızca bir değişkenden oluşan başlık: "{{token}}" veya "Bearer {{token}}".
    private static final Pattern PLACEHOLDER_ONLY = Pattern.compile("^\\s*([A-Za-z]+\\s+)?" + PLACEHOLDER.pattern() + "\\s*$");

    // Adı bunlardan birini içeren değişkenler sır sayılır: değeri ekranda gösterilmez, metinde maskelenir,
    // düz metin saklanan yerlere (senaryo varsayılanları) yazılmaz.
    private static final Pattern SECRET_NAME =
            Pattern.compile("(?i)(token|password|passwd|secret|api_?key|credential|cvv)");

    private Variables() {
    }

    /** Değişken adı sır gibi mi? Ör. accessToken, dbPassword, apiKey. */
    public static boolean isSecretName(String name) {
        return SECRET_NAME.matcher(name).find();
    }

    /** {{data.x}} gibi veri seti sütununa başvuran bir ad mı? */
    public static boolean isDataName(String name) {
        return name.startsWith(DATA_PREFIX);
    }

    /** "data.amount" → "amount" */
    public static String dataColumn(String name) {
        return name.substring(DATA_PREFIX.length());
    }

    /**
     * Kullanıcının çalıştırırken girdiği değişkenleri denetler (tek test ve senaryo çalıştırma ortak).
     * Geçersiz ad, boş ya da çok uzun değer → 400.
     *
     * "data.amount" gibi adlar da kabul edilir: {{data.amount}} kullanan bir test tek başına çalıştırılırken
     * kullanıcı veri setinin bir satırını elle girebilsin. Senaryoda bu değerleri veri seti satırı ezer.
     */
    public static void checkInput(Map<String, String> variables) {
        variables.forEach((name, value) -> {
            if (name == null || !(NAME.matcher(name).matches() || DATA_NAME.matcher(name).matches())) {
                throw new BadRequestException("Geçersiz değişken adı: '" + name + "'");
            }
            if (value == null) {
                throw new BadRequestException("Değişkenin değeri boş olamaz: " + name);
            }
            if (value.length() > 10_000) {
                throw new BadRequestException("Değişken değeri en fazla 10.000 karakter olabilir: " + name);
            }
        });
    }

    /**
     * Senaryo/takım varsayılan değişkenlerini denetler. Bunlar düz metin saklanır: ad kuralına uymalı ve sır
     * olmamalı. Sır gereken değişken (ör. accessToken) ya bir testte yanıttan çekilmeli ya da her çalıştırmada
     * elle girilmeli.
     *
     * @return adlara göre sıralı kopya (TreeMap): ekranda ve denetim kaydında hep aynı sırada görünsün
     */
    public static Map<String, String> checkDefaults(Map<String, String> defaults) {
        checkInput(defaults);
        Map<String, String> result = new TreeMap<>();
        defaults.forEach((name, value) -> {
            if (isDataName(name)) {
                throw new BadRequestException("'" + name + "' veri setinden gelir, varsayılan olarak girilemez."
                        + " Senaryoya bu sütunu içeren bir veri seti bağlayın.");
            }
            if (isSecretName(name)) {
                throw new BadRequestException("Sır içeren değişken varsayılan olarak kaydedilemez: " + name
                        + ". Bir testte yanıttan çekin ya da çalıştırırken girin.");
            }
            result.put(name, value);
        });
        return result;
    }

    /** Metindeki tüm {{...}} yerlerini doldurur. Tanımsız olanlar "missing" kümesine eklenir, metinde aynen kalır. */
    public static String resolve(String text, Map<String, String> values, Set<String> missing) {
        if (text == null || !text.contains("{{")) {
            return text;
        }
        Matcher matcher = PLACEHOLDER.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = name.startsWith("$") ? builtIn(name) : values.get(name);
            if (value == null) {
                missing.add(name);
                value = matcher.group();
            }
            // quoteReplacement: değerdeki "$" ve "\" karakterleri regex'te özel anlam taşımasın.
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** Metinde geçen değişken adları, ör. "{{a}}-{{b}}" → [a, b]. */
    public static Set<String> namesIn(String text) {
        Set<String> names = new LinkedHashSet<>();
        if (text != null) {
            Matcher matcher = PLACEHOLDER.matcher(text);
            while (matcher.find()) {
                names.add(matcher.group(1));
            }
        }
        return names;
    }

    /**
     * Değer sabit bir sır değil, yalnızca değişken mi? Ör. "Bearer {{accessToken}}".
     * Böyle bir Authorization başlığı kaydedilebilir: düz metin sır içermiyor, token çalıştırırken
     * önceki adımdan (ör. POST /auth/token) gelir.
     */
    public static boolean isPlaceholderOnly(String value) {
        return value != null && PLACEHOLDER_ONLY.matcher(value).matches();
    }

    private static String builtIn(String name) {
        return switch (name) {
            case "$uuid" -> UUID.randomUUID().toString();
            case "$timestamp" -> String.valueOf(System.currentTimeMillis());
            case "$isoTimestamp" -> Instant.now().toString();
            case "$randomInt" -> String.valueOf(ThreadLocalRandom.current().nextInt(1_000_000));
            default -> null; // bilinmeyen hazır değişken → tanımsız sayılır
        };
    }
}
