package com.demir.testhub.variable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;

/**
 * İstek şablonundaki {{...}} yer tutucularını değerleriyle doldurur.
 *
 * İki yol var:
 * 1. resolveText: path parametresi, sorgu, başlık, beklenen değer. Hepsi düz metin; değerin metin hali yazılır.
 * 2. resolveBody: gövde. Gövde JSON ise ({ ya da [ ile başlıyorsa) JSON kurallarına göre doldurulur:
 *
 *    "amount": "{{data.amount}}"     tırnak içinde YALNIZCA değişken → değerin kendi türü:
 *                                    sayı 1000, true, null, nesne; metinse "KGS" (tırnaklı)
 *    "note": "Ref: {{fn.uuid()}}"    metnin bir parçası → değer metne kaçışlı eklenir (değerdeki " → \")
 *    "amount": {{data.amount}}       tırnaksız (eski yazım) → değer olduğu gibi yazılır
 *
 *    Gövdenin geri kalanına dokunulmaz: boşluklar, satır sonları, 10.50 gibi sayılar aynen kalır. Bunun için
 *    gövde bir JSON kütüphanesiyle ayrıştırılıp yeniden yazılmıyor, karakter karakter taranıyor ("tarayıcı",
 *    scanner): tırnaklı metinlerin nerede başlayıp bittiğini bilmek yetiyor.
 *
 *    JSON değilse (XML, form verisi, düz metin) resolveText ile aynı: tür ve kaçış yok.
 *
 * Değeri bulunamayan yer tutucu metinde AYNEN kalır ve "missing" kümesine eklenir; çağıran (TestRunner) bu durumda
 * isteği göndermez.
 */
public final class TemplateResolver {

    /** Bir başvurunun değerini verir; yoksa null. Çalıştırma bağlamı (VariableContext) bunu sağlar. */
    @FunctionalInterface
    public interface Lookup {
        TypedValue find(VariableRef ref);
    }

    private TemplateResolver() {
    }

    /**
     * Aynı başvuruyu ikinci kez sormayan, ilk cevabı (bulunamadıysa null'ı da) hatırlayan bir Lookup. Formülü hem
     * göstermek (değerleri yazılmış hali) hem hesaplamak gerektiğinde: iki iş de aynı değeri görsün.
     * {{fn.randomInt()}} gibi her okunuşta yeni değer üreten fonksiyonlarda bu önemli.
     */
    public static Lookup readOnce(Lookup lookup) {
        Map<String, TypedValue> seen = new HashMap<>();
        return ref -> {
            if (!seen.containsKey(ref.raw())) {
                seen.put(ref.raw(), lookup.find(ref));
            }
            return seen.get(ref.raw());
        };
    }

    /**
     * Şablonun değeri, türüyle: şablonun TAMAMI tek bir değişkense ("{{data.tutar}}") değişkenin kendi değeri
     * (sayı sayı kalır); değilse doldurulmuş metin ("ACC-{{data.no}}" → "ACC-7"). Bulunamayan değişken missing'e
     * eklenir; o zaman dönen değer kullanılmamalı.
     */
    public static TypedValue resolveValue(String template, Lookup lookup, Set<String> missing) {
        VariableRef whole = Placeholders.whole(template.trim());
        if (whole != null) {
            TypedValue value = find(whole, lookup, missing);
            return value == null ? TypedValue.text(template) : value;
        }
        return TypedValue.text(resolveText(template, lookup, missing));
    }

    public static String resolveText(String text, Lookup lookup, Set<String> missing) {
        return Placeholders.replace(text, ref -> {
            TypedValue value = find(ref, lookup, missing);
            return value == null ? null : value.text();
        });
    }

    public static String resolveBody(String template, Lookup lookup, Set<String> missing) {
        if (template == null || !template.contains("{{")) {
            return template;
        }
        String start = template.stripLeading();
        if (!start.startsWith("{") && !start.startsWith("[")) {
            return resolveText(template, lookup, missing);
        }
        StringBuilder out = new StringBuilder(template.length() + 32);
        int i = 0;
        while (i < template.length()) {
            char c = template.charAt(i);
            if (c == '"') {
                int end = closingQuote(template, i + 1);
                if (end < 0) {
                    // Kapanmayan tırnak: JSON zaten bozuk. Kalanı düz metin gibi doldur, hedef servis hatayı söylesin.
                    out.append(resolveText(template.substring(i), lookup, missing));
                    break;
                }
                out.append(resolveString(template.substring(i + 1, end), lookup, missing));
                i = end + 1;
            } else if (c == '{' && template.startsWith("{{", i)) {
                // Tırnak dışında bir yer tutucu: {"amount": {{data.amount}}}. Değer olduğu gibi yazılır.
                Matcher matcher = Placeholders.PATTERN.matcher(template).region(i, template.length());
                if (matcher.lookingAt()) {
                    out.append(resolveText(matcher.group(), lookup, missing));
                    i = matcher.end();
                } else {
                    out.append(c);
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** Tırnaklar arasındaki metin (tırnaklar hariç) → tırnaklarıyla birlikte doldurulmuş hali. */
    private static String resolveString(String content, Lookup lookup, Set<String> missing) {
        VariableRef whole = Placeholders.whole(content);
        if (whole != null) {
            TypedValue value = find(whole, lookup, missing);
            return value == null ? "\"" + content + "\"" : value.jsonLiteral();
        }
        return "\"" + Placeholders.replace(content, ref -> {
            TypedValue value = find(ref, lookup, missing);
            return value == null ? null : TypedValue.escapeJson(value.text());
        }) + "\"";
    }

    /** Açılan tırnağın kapandığı yer; "\"" (kaçışlı tırnak) metni bitirmez. Kapanmıyorsa -1. */
    private static int closingQuote(String text, int from) {
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                i++; // kaçış: sonraki karakteri atla (\" ya da \\)
            } else if (c == '"') {
                return i;
            }
        }
        return -1;
    }

    private static TypedValue find(VariableRef ref, Lookup lookup, Set<String> missing) {
        TypedValue value = ref.valid() ? lookup.find(ref) : null;
        if (value == null) {
            missing.add(ref.raw());
        }
        return value;
    }
}
