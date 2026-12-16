package com.demir.testhub.dataset;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.testcase.Variables;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Veri seti içeriğinin kuralları. Hem kaydederken hem içe aktarırken (CSV/JSON) aynı kurallar uygulanır.
 *
 * - Sütun adı bir değişken adı gibi olmalı ({{data.amount}} diye kullanılacak): harf ya da _ ile başlar,
 *   harf, rakam ve _ içerir. Boşluk ve Türkçe karakter olmaz.
 * - Sütun adı sır gibi olamaz (password, token...): veri setleri DÜZ METİN saklanır ve ekranda açıkça görünür.
 * - Aynı sütun iki kez olamaz (büyük/küçük harf farkı da sayılmaz: "Amount" ve "amount" karışır).
 * - Satırda bilinmeyen sütun olamaz; eksik sütun boş metin ("") olur.
 */
final class DatasetRules {

    static final int MAX_COLUMNS = 50;
    static final int MAX_ROWS = 1000;
    static final int MAX_VALUE_LENGTH = 10_000;

    private DatasetRules() {
    }

    /** Kuralları denetler ve içeriği tek biçime getirir (her satırda her sütun, sütun sırasıyla). */
    static DatasetContent normalize(List<String> columns, List<Map<String, String>> rows) {
        checkColumns(columns);
        if (rows.size() > MAX_ROWS) {
            throw new BadRequestException("Bir veri setinde en fazla " + MAX_ROWS + " satır olabilir (gelen: "
                    + rows.size() + ").");
        }
        Set<String> known = Set.copyOf(columns);
        List<Map<String, String>> normalized = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            Map<String, String> row = rows.get(i) == null ? Map.of() : rows.get(i);
            int rowNumber = i + 1;
            for (String key : row.keySet()) {
                if (!known.contains(key)) {
                    throw new BadRequestException(rowNumber + ". satırda bilinmeyen sütun: '" + key + "'");
                }
            }
            // LinkedHashMap: eklenme sırasını korur; satır her zaman sütun sırasıyla döner.
            Map<String, String> clean = new LinkedHashMap<>();
            for (String column : columns) {
                String value = row.get(column);
                if (value != null && value.length() > MAX_VALUE_LENGTH) {
                    throw new BadRequestException(rowNumber + ". satır, '" + column + "': değer en fazla "
                            + MAX_VALUE_LENGTH + " karakter olabilir.");
                }
                clean.put(column, value == null ? "" : value);
            }
            normalized.add(clean);
        }
        return new DatasetContent(List.copyOf(columns), normalized);
    }

    private static void checkColumns(List<String> columns) {
        if (columns.isEmpty()) {
            throw new BadRequestException("Veri setinde en az bir sütun olmalı.");
        }
        if (columns.size() > MAX_COLUMNS) {
            throw new BadRequestException("Bir veri setinde en fazla " + MAX_COLUMNS + " sütun olabilir.");
        }
        Set<String> seen = new HashSet<>();
        for (String column : columns) {
            if (column == null || !Variables.NAME.matcher(column).matches()) {
                throw new BadRequestException("Geçersiz sütun adı: '" + column + "'. Harf ya da _ ile başlamalı; "
                        + "yalnızca İngilizce harf, rakam ve _ içermeli (boşluk ve Türkçe karakter olmaz). "
                        + "Adımlarda {{data.sutunAdi}} diye kullanılır.");
            }
            if (Variables.isSecretName(column)) {
                throw new BadRequestException("Sır gibi görünen sütun adı kullanılamaz: " + column
                        + ". Veri setleri düz metin saklanır; token ve şifreleri bir adımda yanıttan çekin.");
            }
            // Locale.ROOT: büyük/küçük harf çevirisi dilden bağımsız olsun (Türkçede "I" → "ı" olur).
            if (!seen.add(column.toLowerCase(Locale.ROOT))) {
                throw new BadRequestException("Aynı sütun iki kez var: " + column);
            }
        }
    }
}
