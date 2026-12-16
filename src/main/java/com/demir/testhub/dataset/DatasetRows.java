package com.demir.testhub.dataset;

import com.demir.testhub.variable.TypedValue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Senaryo motorunun bir veri setinden ihtiyaç duyduğu her şey: adı (sonuçta görünür), sütunları ve türlerini
 * (adımların istediği sütunlar var mı? JSON'a nasıl yazılacak?) ve satırları (her biri bir iterasyon).
 */
public record DatasetRows(Long id, String name, List<String> columns, Map<String, ColumnType> columnTypes,
                          List<Map<String, String>> rows) {

    public DatasetRef ref() {
        return new DatasetRef(id, name, columns, rows.size());
    }

    /**
     * Bir satırın değerleri, sütun türleriyle: NUMBER sütunun "1000"ü sayı, BOOLEAN sütunun "true"su mantıksal
     * değer olur. Türlü sütundaki boş hücre null'dır (JSON'da "amount": null; negatif testler için).
     * Değerler kaydederken denetlendiği için burada geçersiz sayı olmaz.
     */
    public Map<String, TypedValue> typed(Map<String, String> row) {
        Map<String, TypedValue> result = new LinkedHashMap<>();
        row.forEach((column, value) -> result.put(column, switch (columnTypes.getOrDefault(column, ColumnType.TEXT)) {
            case TEXT -> TypedValue.text(value);
            case NUMBER -> value.isEmpty() ? TypedValue.nullValue() : TypedValue.number(value);
            case BOOLEAN -> value.isEmpty() ? TypedValue.nullValue() : TypedValue.bool(Boolean.parseBoolean(value));
        }));
        return result;
    }
}
