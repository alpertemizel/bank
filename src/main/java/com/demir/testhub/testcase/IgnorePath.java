package com.demir.testhub.testcase;

import com.demir.testhub.common.BadRequestException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Regresyon karşılaştırmasında yok sayılacak bir JSON alanı. Her çalıştırmada değişen alanlar (id,
 * zaman damgası, izleme numarası...) yok sayılmazsa her çalıştırma "regresyon" sayılırdı.
 *
 * Yazımı JSONPath'in basit bir alt kümesi:
 *   $.id                  → kökteki "id" alanı
 *   $.data.createdAt      → iç içe alan
 *   $.items[0].id         → dizinin ilk elemanının id'si
 *   $.items[*].id         → dizinin TÜM elemanlarının id'si ("*" = herhangi bir eleman/alan)
 *   $.meta.*              → "meta" altındaki tüm alanlar
 *   $['x.y']              → adında nokta olan alan
 * Bir alan yok sayılınca altındaki her şey de yok sayılır ($.meta → meta'nın tüm içeriği).
 *
 * Neden tam JSONPath değil? Karşılaştırma iki JSON'u alan alan gezer ve her alan için "bu yol yok sayılıyor
 * mu?" diye sorar. Basit bir yol kalıbıyla bu tek bir eşleştirmedir; filtreli JSONPath ifadeleri ($..x,
 * [?(@.a > 1)]) bu soruya kolayca cevap veremez.
 */
public final class IgnorePath {

    public static final int MAX_PATHS = 50;
    private static final int MAX_LENGTH = 500;

    /** Bir yoldaki "herhangi bir alan / eleman" işareti. */
    public static final Object WILDCARD = new Object() {
        @Override
        public String toString() {
            return "*";
        }
    };

    // ".ad" yazımında kullanılabilen alan adları; diğerleri ['...'] ile yazılır.
    private static final Pattern SIMPLE_NAME = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$-]*");

    private final String text;
    // Her parça: String (alan adı), Integer (dizi sırası) ya da WILDCARD
    private final List<Object> segments;

    private IgnorePath(String text, List<Object> segments) {
        this.text = text;
        this.segments = segments;
    }

    public String text() {
        return text;
    }

    /** Kaydetmeden önce: boşlukları kırp, tekrarları at, her yolu denetle (hatalıysa 400). */
    static List<String> normalize(List<String> paths) {
        List<String> list = paths == null ? List.of() : paths;
        if (list.size() > MAX_PATHS) {
            throw new BadRequestException("En fazla " + MAX_PATHS + " yok sayılan alan olabilir");
        }
        Set<String> result = new LinkedHashSet<>();
        for (String path : list) {
            result.add(parse(path).text);
        }
        return List.copyOf(result);
    }

    public static IgnorePath parse(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.length() > MAX_LENGTH) {
            throw new BadRequestException("Yok sayılan alan en fazla " + MAX_LENGTH + " karakter olabilir");
        }
        if (!text.startsWith("$")) {
            throw invalid(raw, "'$' ile başlamalı, ör. $.id");
        }
        List<Object> segments = new ArrayList<>();
        int i = 1;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '.') {
                int start = ++i;
                while (i < text.length() && text.charAt(i) != '.' && text.charAt(i) != '[') {
                    i++;
                }
                String name = text.substring(start, i);
                if (name.isEmpty()) {
                    throw invalid(raw, "'.' sonrasında alan adı olmalı ('..' desteklenmiyor)");
                }
                segments.add(name.equals("*") ? WILDCARD : name);
            } else if (c == '[') {
                int end = text.indexOf(']', i);
                if (end < 0) {
                    throw invalid(raw, "'[' kapatılmamış");
                }
                segments.add(bracket(raw, text.substring(i + 1, end)));
                i = end + 1;
            } else {
                throw invalid(raw, "beklenmeyen karakter: '" + c + "'");
            }
        }
        if (segments.isEmpty()) {
            throw invalid(raw, "en az bir alan belirtilmeli; '$' tek başına tüm yanıtı yok sayardı");
        }
        // Metni tek biçime getiriyoruz: "$[\"id\"]" ile "$.id" aynı yol, iki kez kaydedilmesin.
        return new IgnorePath(render(segments), List.copyOf(segments));
    }

    private static Object bracket(String raw, String inner) {
        if (inner.equals("*")) {
            return WILDCARD;
        }
        if (inner.matches("\\d{1,6}")) {
            return Integer.valueOf(inner);
        }
        if (inner.length() >= 2 && (inner.startsWith("'") && inner.endsWith("'")
                || inner.startsWith("\"") && inner.endsWith("\""))) {
            return inner.substring(1, inner.length() - 1);
        }
        throw invalid(raw, "köşeli parantez içinde sayı, * ya da tırnaklı alan adı olmalı: [" + inner + "]");
    }

    private static BadRequestException invalid(String raw, String reason) {
        return new BadRequestException("Geçersiz yok sayılan alan '" + raw + "': " + reason);
    }

    /**
     * Bu kalıp verilen yolu (ya da onun bir üst alanını) kapsıyor mu?
     *
     * @param path karşılaştırmanın o an baktığı yer; parçalar String (alan) ya da Integer (dizi sırası)
     */
    public boolean covers(List<Object> path) {
        if (segments.size() > path.size()) {
            return false;
        }
        for (int i = 0; i < segments.size(); i++) {
            Object pattern = segments.get(i);
            if (pattern != WILDCARD && !pattern.equals(path.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** Yolu ekranda gösterilecek metne çevirir: [data, items, 0, id] → $.data.items[0].id */
    public static String render(List<Object> path) {
        StringBuilder sb = new StringBuilder("$");
        for (Object segment : path) {
            if (segment == WILDCARD) {
                sb.append("[*]");
            } else if (segment instanceof Integer index) {
                sb.append('[').append(index).append(']');
            } else if (SIMPLE_NAME.matcher((String) segment).matches()) {
                sb.append('.').append(segment);
            } else {
                sb.append("['").append(segment).append("']");
            }
        }
        return sb.toString();
    }
}
