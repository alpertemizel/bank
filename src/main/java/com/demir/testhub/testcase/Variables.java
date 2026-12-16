package com.demir.testhub.testcase;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.variable.Placeholders;
import com.demir.testhub.variable.SecretNames;
import com.demir.testhub.variable.VariableRef;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Değişken adlarının kuralları ve kullanıcıdan gelen değişkenlerin denetimi.
 *
 * Değişkenler test case'in değer alanlarında kullanılabilir: path parametresi değeri, query değeri, başlık değeri,
 * gövde ve doğrulamanın beklenen değeri. Path şablonunun kendisinde değil ({paymentId} zaten path parametresi).
 *
 * Yer tutucuların biçimi ve kapsamları (data., env., secret., steps., run., fn.) VariableRef'te; doldurma işi
 * TemplateResolver'da (Faz 2). Bu sınıf testcase paketinin onlara açılan kapısı: kaydederken sözdizimi denetimi,
 * çalıştırırken girilen değişkenlerin denetimi.
 */
public final class Variables {

    /** Değişken adı kuralı: harf veya _ ile başlar; harf, rakam, _ içerir. */
    public static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");

    /** Veri seti sütununa başvuran değişkenlerin ön eki: {{data.amount}} → "amount" sütunu. */
    public static final String DATA_PREFIX = VariableRef.DATA + ".";

    /** "data." + sütun adı (sütun adı da NAME kuralına uyar). */
    public static final Pattern DATA_NAME = Pattern.compile("data\\.[A-Za-z_][A-Za-z0-9_]{0,63}");

    /** "steps." + adım anahtarı + "." + değişken: {{steps.login.accessToken}}. */
    public static final Pattern STEP_NAME =
            Pattern.compile("steps\\.[A-Za-z_][A-Za-z0-9_]{0,63}\\.[A-Za-z_][A-Za-z0-9_]{0,63}");

    private Variables() {
    }

    /** Değişken adı sır gibi mi? Ör. accessToken, dbPassword, apiKey. Kural tek yerde: SecretNames. */
    public static boolean isSecretName(String name) {
        return SecretNames.isSecret(name);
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
     * Kullanıcının çalıştırırken girdiği değişkenleri denetler (tek test, senaryo, takım, zamanlama ortak).
     * Geçersiz ad, boş ya da çok uzun değer → 400.
     *
     * "data.amount" ve "steps.login.accessToken" gibi adlar da kabul edilir: bu değerler normalde veri setinden ya da
     * senaryonun önceki adımından gelir; test tek başına çalıştırılırken kullanıcı elle girebilsin. Senaryoda bu
     * değerleri veri seti satırı / önceki adım ezer. env., secret., run. ve fn. girilemez: onların değeri ortamdan
     * ya da sistemden gelir.
     */
    public static void checkInput(Map<String, String> variables) {
        variables.forEach((name, value) -> {
            if (name == null || !(NAME.matcher(name).matches() || DATA_NAME.matcher(name).matches()
                    || STEP_NAME.matcher(name).matches())) {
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
     * olmamalı. Sır gereken değişken (ör. accessToken) bir testte yanıttan çekilmeli, ortamın gizli değişkeni
     * ({{secret.x}}) olmalı ya da her çalıştırmada elle girilmeli.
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
            if (STEP_NAME.matcher(name).matches()) {
                throw new BadRequestException("'" + name + "' senaryonun bir adımından gelir, varsayılan olarak girilemez.");
            }
            if (isSecretName(name)) {
                throw new BadRequestException("Sır içeren değişken varsayılan olarak kaydedilemez: " + name
                        + ". Bir testte yanıttan çekin, ortamın gizli değişkeni yapın ({{secret." + name
                        + "}}) ya da çalıştırırken girin.");
            }
            result.put(name, value);
        });
        return result;
    }

    /**
     * Kaydederken: metindeki yer tutucular geçerli mi? Bilinmeyen kapsam ({{foo.bar}}), yanlış parça sayısı
     * ({{steps.login}}), bilinmeyen fonksiyon ya da hatalı argüman → 400. Böylece yazım hatası çalıştırınca
     * "tanımsız değişken" olarak değil, kaydederken hemen görünür.
     *
     * @param where hata mesajında alanın adı, ör. "Gövde"
     */
    public static void checkPlaceholders(String text, String where) {
        Placeholders.refsIn(text).stream()
                .filter(ref -> !ref.valid())
                .findFirst()
                .ifPresent(ref -> {
                    throw new BadRequestException(where + ": " + ref.problem());
                });
    }

    /** Metinde geçen değişken adları, yazıldıkları haliyle: "{{a}}-{{data.b}}" → [a, data.b]. */
    public static Set<String> namesIn(String text) {
        return Placeholders.namesIn(text);
    }

    /**
     * Değer sabit bir sır değil, yalnızca değişken mi? Ör. "Bearer {{accessToken}}" ya da "{{secret.apiKey}}".
     * Böyle bir Authorization başlığı kaydedilebilir: düz metin sır içermiyor, değer çalıştırırken gelir.
     */
    public static boolean isPlaceholderOnly(String value) {
        return Placeholders.isPlaceholderOnly(value);
    }
}
