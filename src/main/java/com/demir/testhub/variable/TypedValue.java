package com.demir.testhub.variable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Bir değişkenin değeri ve türü. Değer her zaman metin olarak da durur (başlık, path, sorgu parametresi metindir);
 * tür yalnızca JSON gövdede önemlidir:
 *
 *   gövde: {"amount": "{{data.amount}}"}
 *   amount TEXT ise   → {"amount": "1000"}   (metin)
 *   amount NUMBER ise → {"amount": 1000}     (sayı; tırnaklar kalkar)
 *
 * Türler nereden gelir:
 * - Yanıttan JSONPath ile çekilen değer, JSON'daki türünü korur (sayı, true/false, null, nesne/dizi).
 * - Veri setinin sütun türü (V19): Metin / Sayı / Doğru-Yanlış.
 * - fn.randomInt(), fn.timestamp(), run.id gibi sayı üreten kaynaklar.
 * - Kullanıcının girdiği değişkenler, ortam değişkenleri ve başlıktan çekilenler hep metin.
 *
 * @param text değerin metin hali: sayı "10.50", mantıksal "true", null "null", nesne/dizi JSON metni
 */
public record TypedValue(String text, ValueType type) {

    // JSON'un sayı yazımı: -12, 0, 10.50, 1e5. Baştaki sıfır olmaz ("007" sayı değil, metin).
    private static final Pattern JSON_NUMBER = Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

    // numberText'in düz yazacağı en büyük ölçek (ondalık basamak ya da sondaki sıfır sayısı).
    private static final int MAX_PLAIN_SCALE = 100;

    public enum ValueType {
        TEXT, NUMBER, BOOLEAN, NULL, JSON
    }

    public static TypedValue text(String text) {
        return new TypedValue(text, ValueType.TEXT);
    }

    /** @throws IllegalArgumentException metin JSON sayı biçiminde değilse */
    public static TypedValue number(String text) {
        if (!isJsonNumber(text)) {
            throw new IllegalArgumentException("Sayı değil: " + text);
        }
        return new TypedValue(text, ValueType.NUMBER);
    }

    public static TypedValue bool(boolean value) {
        return new TypedValue(String.valueOf(value), ValueType.BOOLEAN);
    }

    public static TypedValue nullValue() {
        return new TypedValue("null", ValueType.NULL);
    }

    /** "1000", "-5", "10.50" gibi JSON'a tırnaksız yazılabilecek bir sayı mı? */
    public static boolean isJsonNumber(String text) {
        return text != null && JSON_NUMBER.matcher(text).matches();
    }

    /**
     * JSONPath'in okuduğu değerden (json-path kütüphanesi Java nesneleri döner): String → metin, Number → sayı,
     * Boolean → mantıksal, null → null, Map/List (nesne/dizi) → JSON.
     *
     * @param jsonText nesne ve diziler için değerin JSON metni (çağıran üretir; kütüphanenin yazıcısıyla)
     */
    public static TypedValue fromJson(Object value, String jsonText) {
        return switch (value) {
            case null -> nullValue();
            case String s -> text(s);
            case Boolean b -> bool(b);
            case BigDecimal d -> number(numberText(d));
            case Number n -> isJsonNumber(n.toString()) ? number(n.toString()) : text(n.toString());
            case Map<?, ?> m -> new TypedValue(jsonText, ValueType.JSON);
            case List<?> l -> new TypedValue(jsonText, ValueType.JSON);
            default -> text(String.valueOf(value));
        };
    }

    /**
     * Ondalık sayının metni, ölçeğiyle: 50000.00 → "50000.00" (yanıtta nasıl yazıldıysa). toPlainString "1E+3"
     * yerine "1000" yazar; ama "1e999999999" gibi bir değerde milyarlarca sıfır üretir. Yanıtı karşı sistem verir,
     * buna güvenemeyiz: üs çok büyükse bilimsel yazım ("1E+999999999") kalır, o da geçerli bir JSON sayısıdır.
     */
    public static String numberText(BigDecimal number) {
        return Math.abs((long) number.scale()) > MAX_PLAIN_SCALE ? number.toString() : number.toPlainString();
    }

    /**
     * JSON gövdede, tırnaklar içinde YALNIZCA bu değişken varken ("{{x}}") yazılacak hali: metin tırnaklı ve
     * kaçışlı ("A \"B\""), diğerleri tırnaksız (1000, true, null, {"a":1}).
     */
    public String jsonLiteral() {
        return type == ValueType.TEXT ? "\"" + escapeJson(text) + "\"" : text;
    }

    /**
     * JSON metninin içine yazılacak hale getirir: " → \", \ → \\, satır sonu → \n, diğer kontrol karakterleri
     * → \\u00XX. Gövdedeki "Açıklama: {{not}}" gibi bir metne tırnak içeren değer gelince JSON bozulmasın diye.
     */
    public static String escapeJson(String value) {
        StringBuilder result = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                case '\b' -> result.append("\\b");
                case '\f' -> result.append("\\f");
                default -> {
                    if (c < 0x20) {
                        result.append(String.format("\\u%04x", (int) c));
                    } else {
                        result.append(c);
                    }
                }
            }
        }
        return result.toString();
    }
}
