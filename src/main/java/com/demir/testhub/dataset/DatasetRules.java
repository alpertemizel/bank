package com.demir.testhub.dataset;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.variable.TypedValue;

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
 * - Sütun türü (V19) NUMBER ise dolu hücreler JSON sayısı olmalı (1000, -5, 10.50; "1.000" ya da "1,5" olmaz);
 *   BOOLEAN ise true ya da false (TRUE/False da kabul, küçük harfe çevrilir). Boş hücre her türde serbest.
 */
final class DatasetRules {

    static final int MAX_COLUMNS = 50;
    static final int MAX_ROWS = 1000;
    static final int MAX_VALUE_LENGTH = 10_000;

    private DatasetRules() {
    }

    /**
     * Kuralları denetler ve içeriği tek biçime getirir (her satırda her sütun, sütun sırasıyla; her sütunun türü).
     *
     * @param types sütun → tür; yazılmayan sütun TEXT. null olabilir (hepsi TEXT).
     */
    static DatasetContent normalize(List<String> columns, Map<String, ColumnType> types,
                                    List<Map<String, String>> rows) {
        checkColumns(columns);
        Map<String, ColumnType> columnTypes = columnTypes(columns, types == null ? Map.of() : types);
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
                clean.put(column, typedValue(value == null ? "" : value, columnTypes.get(column), rowNumber, column));
            }
            normalized.add(clean);
        }
        return new DatasetContent(List.copyOf(columns), columnTypes, normalized);
    }

    /** Her sütunun türü, sütun sırasıyla. Bilinmeyen sütunun türü verilmişse 400. */
    private static Map<String, ColumnType> columnTypes(List<String> columns, Map<String, ColumnType> types) {
        for (String column : types.keySet()) {
            if (!columns.contains(column)) {
                throw new BadRequestException("Türü verilen sütun tabloda yok: '" + column + "'");
            }
        }
        Map<String, ColumnType> result = new LinkedHashMap<>();
        for (String column : columns) {
            ColumnType type = types.get(column);
            result.put(column, type == null ? ColumnType.TEXT : type);
        }
        return result;
    }

    /** Hücre değeri türüne uygun mu? BOOLEAN değerler küçük harfe çevrilir; diğerleri olduğu gibi kalır. */
    private static String typedValue(String value, ColumnType type, int rowNumber, String column) {
        if (value.isEmpty() || type == ColumnType.TEXT) {
            return value;
        }
        if (type == ColumnType.NUMBER) {
            if (!TypedValue.isJsonNumber(value)) {
                throw new BadRequestException(rowNumber + ". satır, '" + column + "' sayı sütunu: '" + value
                        + "' sayı değil. Ondalık ayırıcı nokta olmalı (10.50), binlik ayırıcı olmamalı (1000).");
            }
            return value;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (!lower.equals("true") && !lower.equals("false")) {
            throw new BadRequestException(rowNumber + ". satır, '" + column + "' doğru/yanlış sütunu: değer true ya da "
                    + "false olmalı (gelen: '" + value + "').");
        }
        return lower;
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
                        + ". Veri setleri düz metin saklanır; token ve şifreleri bir adımda yanıttan çekin "
                        + "ya da ortamın gizli değişkeni yapın ({{secret." + column + "}}).");
            }
            // Locale.ROOT: büyük/küçük harf çevirisi dilden bağımsız olsun (Türkçede "I" → "ı" olur).
            if (!seen.add(column.toLowerCase(Locale.ROOT))) {
                throw new BadRequestException("Aynı sütun iki kez var: " + column);
            }
        }
    }
}
