package com.demir.testhub.variable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Bir {{...}} yer tutucusunun içindeki başvuru, ayrıştırılmış hali. Değişkenler KAPSAMLARA ayrılır; ön ek değerin
 * nereden geleceğini söyler (mimari belgedeki "explicit variable scopes"):
 *
 *   {{musteriNo}}                düz ad: çalıştırırken girilen, varsayılan ya da önceki adımın yanıttan çektiği
 *   {{data.amount}}              veri setinin o anki satırı (V18)
 *   {{env.currency}}             adımın gittiği ORTAMIN değişkeni (DEV'de bir değer, TEST'te başka)
 *   {{secret.testPassword}}      ortamın GİZLİ değişkeni: şifreli saklanır, sonuçlarda maskelenir
 *   {{steps.login.accessToken}}  senaryoda "login" anahtarlı adımın yanıttan çektiği accessToken
 *   {{run.id}}                   çalıştırmanın bilgisi: id, iteration, startedAt
 *   {{fn.uuid()}}                izinli fonksiyonlar (bkz. Functions); her kullanımda yeni değer üretir
 *   {{$uuid}}                    eski yazım (Faz 1 öncesi); {{fn.uuid()}} ile aynı, geriye uyumluluk için duruyor
 *
 * @param kind     kapsam
 * @param raw      kullanıcının yazdığı hali, boşluksuz: "steps.login.accessToken". Hata mesajlarında ve
 *                 "eksik değişken" listelerinde bu görünür.
 * @param name     kapsam içindeki ad: data sütunu, env/secret adı, adımın değişkeni, run alanı, fonksiyon adı
 * @param stepKey  yalnızca STEP: adımın anahtarı ("login")
 * @param args     yalnızca FUNCTION: tamsayı argümanlar, ör. fn.randomInt(1, 100) → [1, 100]
 * @param problem  geçersizse nedeni (Türkçe, kullanıcıya gösterilir); geçerliyse null
 */
public record VariableRef(Kind kind, String raw, String name, String stepKey, List<Long> args, String problem) {

    public enum Kind {
        PLAIN, DATA, ENV, SECRET, STEP, RUN, FUNCTION, LEGACY, INVALID
    }

    public static final String DATA = "data";
    public static final String ENV = "env";
    public static final String SECRET = "secret";
    public static final String STEPS = "steps";
    public static final String RUN = "run";
    public static final String FN = "fn";

    /** run.* alanları (bkz. RunInfo). */
    public static final Set<String> RUN_FIELDS = Set.of("id", "iteration", "startedAt");

    private static final String SCOPES = "data, env, secret, steps, run, fn";

    public boolean valid() {
        return problem == null;
    }

    /**
     * "steps.login.accessToken" gibi bir metni ayrıştırır. Biçim (harf/rakam/nokta) Placeholders'ın düzenli
     * ifadesiyle zaten denetlenmiş olmalı; burada kapsamın ve parça sayısının doğruluğuna bakılır.
     * Hata fırlatmaz: geçersizse problem alanı dolu döner (kaydederken 400'e, çalıştırırken "tanımsız"a döner).
     */
    public static VariableRef parse(String raw) {
        if (raw.startsWith("$")) {
            String problem = Functions.isLegacy(raw) ? null
                    : "Bilinmeyen hazır değişken: {{" + raw + "}}. Kullanılabilenler: " + Functions.legacyNames();
            return new VariableRef(Kind.LEGACY, raw, raw, null, List.of(), problem);
        }
        if (raw.startsWith(FN + ".") && raw.endsWith(")")) {
            return parseFunction(raw);
        }
        String[] parts = raw.split("\\.");
        if (parts.length == 1) {
            return of(Kind.PLAIN, raw, raw, null);
        }
        return switch (parts[0]) {
            case DATA -> parts.length == 2 ? of(Kind.DATA, raw, parts[1], null)
                    : invalid(raw, "{{data.sutunAdi}} biçiminde olmalı");
            case ENV -> parts.length == 2 ? of(Kind.ENV, raw, parts[1], null)
                    : invalid(raw, "{{env.degiskenAdi}} biçiminde olmalı");
            case SECRET -> parts.length == 2 ? of(Kind.SECRET, raw, parts[1], null)
                    : invalid(raw, "{{secret.degiskenAdi}} biçiminde olmalı");
            case STEPS -> parts.length == 3 ? of(Kind.STEP, raw, parts[2], parts[1])
                    : invalid(raw, "{{steps.adimAnahtari.degiskenAdi}} biçiminde olmalı, ör. {{steps.login.accessToken}}");
            case RUN -> parts.length == 2 && RUN_FIELDS.contains(parts[1]) ? of(Kind.RUN, raw, parts[1], null)
                    : invalid(raw, "run kapsamında yalnızca şunlar var: run.id, run.iteration, run.startedAt");
            case FN -> invalid(raw, "fonksiyon parantezle çağrılır, ör. {{fn.uuid()}}");
            default -> invalid(raw, "bilinmeyen kapsam '" + parts[0] + "'. Kullanılabilenler: " + SCOPES);
        };
    }

    private static VariableRef parseFunction(String raw) {
        int open = raw.indexOf('(');
        String name = raw.substring(FN.length() + 1, open);
        String argText = raw.substring(open + 1, raw.length() - 1).trim();
        List<Long> args = new ArrayList<>();
        if (!argText.isEmpty()) {
            for (String part : argText.split(",")) {
                try {
                    args.add(Long.parseLong(part.trim()));
                } catch (NumberFormatException e) {
                    return new VariableRef(Kind.FUNCTION, raw, name, null, List.of(),
                            "{{" + raw + "}}: argümanlar tamsayı olmalı (ör. fn.randomInt(1, 100))");
                }
            }
        }
        String problem = Functions.check(name, args);
        return new VariableRef(Kind.FUNCTION, raw, name, null, List.copyOf(args),
                problem == null ? null : "{{" + raw + "}}: " + problem);
    }

    private static VariableRef of(Kind kind, String raw, String name, String stepKey) {
        return new VariableRef(kind, raw, name, stepKey, List.of(), null);
    }

    private static VariableRef invalid(String raw, String problem) {
        return new VariableRef(Kind.INVALID, raw, raw, null, List.of(), "Geçersiz değişken {{" + raw + "}}: " + problem);
    }
}
