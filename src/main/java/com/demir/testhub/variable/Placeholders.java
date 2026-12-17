package com.demir.testhub.variable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Metinde {{...}} yer tutucularını bulur ve değiştirir. Hangi yer tutucunun ne anlama geldiği VariableRef'te.
 *
 * Tanınan biçimler (kenarlardaki boşluk serbest: {{ data.amount }} de olur):
 *   {{ad}}, {{kapsam.ad}}, {{steps.adim.ad}}   harf/rakam/_ ve aralarında nokta
 *   {{fn.ad(1, 2)}}                             fonksiyon çağrısı
 *   {{$uuid}}                                    eski hazır değişkenler
 * Bunlara benzemeyen "{{ merhaba dünya }}" gibi metinler yer tutucu sayılmaz, olduğu gibi gönderilir.
 */
public final class Placeholders {

    private static final String NAME = "[A-Za-z_][A-Za-z0-9_]*";
    // "|" düzenli ifadede "ya da": eski $'lı ad, fonksiyon çağrısı ya da noktalı ad.
    // [^(){}]* : parantez ve süslü parantez dışında her şey (argümanlar, virgül, boşluk).
    private static final String REFERENCE =
            "\\$" + NAME + "|fn\\." + NAME + "\\([^(){}]*\\)|" + NAME + "(?:\\." + NAME + ")*";

    /** Bir yer tutucu. group(1): içindeki başvuru, boşluksuz (ör. "steps.login.accessToken"). */
    static final Pattern PATTERN = Pattern.compile("\\{\\{\\s*(" + REFERENCE + ")\\s*}}");

    // Değeri yalnızca bir değişkenden oluşan başlık: "{{token}}" ya da "Bearer {{token}}".
    private static final Pattern PLACEHOLDER_ONLY = Pattern.compile("^\\s*([A-Za-z]+\\s+)?" + PATTERN.pattern() + "\\s*$");

    private Placeholders() {
    }

    /** Metindeki başvurular, geçtikleri sırayla (tekrarlar dahil). */
    public static List<VariableRef> refsIn(String text) {
        List<VariableRef> refs = new ArrayList<>();
        if (text != null && text.contains("{{")) {
            Matcher matcher = PATTERN.matcher(text);
            while (matcher.find()) {
                refs.add(VariableRef.parse(canonical(matcher.group(1))));
            }
        }
        return refs;
    }

    /** Metinde geçen başvuruların yazıldığı hali, tekrarsız: "{{a}}-{{data.b}}" → [a, data.b]. */
    public static Set<String> namesIn(String text) {
        Set<String> names = new LinkedHashSet<>();
        refsIn(text).forEach(ref -> names.add(ref.raw()));
        return names;
    }

    /**
     * Her yer tutucuyu replacer'ın verdiği metinle değiştirir. replacer null dönerse yer tutucu olduğu gibi kalır.
     */
    static String replace(String text, Function<VariableRef, String> replacer) {
        if (text == null || !text.contains("{{")) {
            return text;
        }
        Matcher matcher = PATTERN.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String value = replacer.apply(VariableRef.parse(canonical(matcher.group(1))));
            // quoteReplacement: değerdeki "$" ve "\" karakterleri regex'te özel anlam taşımasın.
            matcher.appendReplacement(result, Matcher.quoteReplacement(value == null ? matcher.group() : value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /**
     * Metinde bir konumda başlayan yer tutucu.
     *
     * @param end yer tutucunun bittiği yerin bir sonrası ("}}" dahil)
     */
    public record Match(VariableRef ref, int end) {
    }

    /** text'in from konumunda bir yer tutucu başlıyorsa onu, başlamıyorsa null döner. Formül ayrıştırıcısı kullanır. */
    public static Match matchAt(String text, int from) {
        Matcher matcher = PATTERN.matcher(text).region(from, text.length());
        return matcher.lookingAt() ? new Match(VariableRef.parse(canonical(matcher.group(1))), matcher.end()) : null;
    }

    /** Metnin TAMAMI tek bir yer tutucu mu ("{{data.amount}}")? Öyleyse başvurusu, değilse null. */
    static VariableRef whole(String text) {
        Matcher matcher = PATTERN.matcher(text);
        return matcher.matches() ? VariableRef.parse(canonical(matcher.group(1))) : null;
    }

    /**
     * Değer sabit bir sır değil, yalnızca değişken mi? Ör. "Bearer {{accessToken}}" ya da "{{secret.apiKey}}".
     * Böyle bir Authorization başlığı kaydedilebilir: düz metin sır içermiyor, değer çalıştırırken gelir.
     */
    public static boolean isPlaceholderOnly(String value) {
        return value != null && PLACEHOLDER_ONLY.matcher(value).matches();
    }

    // fn.randomInt( 1 ,100 ) → fn.randomInt(1, 100): aynı çağrının iki yazımı listelerde iki ayrı ad gibi görünmesin.
    private static String canonical(String reference) {
        int open = reference.indexOf('(');
        if (open < 0) {
            return reference;
        }
        String args = reference.substring(open + 1, reference.length() - 1);
        String joined = String.join(", ", args.trim().isEmpty() ? List.of()
                : List.of(args.split(",")).stream().map(String::trim).toList());
        return reference.substring(0, open) + "(" + joined + ")";
    }
}
