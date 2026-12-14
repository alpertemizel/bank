package com.demir.testhub.audit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Güncellemede "ne değişti?" metnini kurar: {@code Ad: DEV → UAT; Adres: http://a → http://b}.
 *
 * Kullanım:
 * <pre>
 *   String details = new Changes()
 *           .add("Ad", environment.getName(), newName)
 *           .add("Adres", environment.getBaseUrl(), newBaseUrl)
 *           .summary();
 * </pre>
 * Değişmeyen alanlar yazılmaz. Sır taşıyan alanlar (token, şifre) buraya ASLA verilmez.
 */
public final class Changes {

    private final List<String> parts = new ArrayList<>();

    public Changes add(String label, Object before, Object after) {
        // Objects.equals: iki değer de null olabilir; a.equals(b) null'da hata verirdi.
        if (!Objects.equals(before, after)) {
            parts.add(label + ": " + show(before) + " → " + show(after));
        }
        return this;
    }

    /** Değişiklik yoksa "Değişiklik yok". */
    public String summary() {
        return summaryOr("Değişiklik yok");
    }

    /** İzlenen alanlarda değişiklik yoksa verilen metin (ör. izlenmeyen alanlar değişmiş olabilir). */
    public String summaryOr(String whenUnchanged) {
        return parts.isEmpty() ? whenUnchanged : String.join("; ", parts);
    }

    private static String show(Object value) {
        return value == null ? "(boş)" : value.toString();
    }
}
