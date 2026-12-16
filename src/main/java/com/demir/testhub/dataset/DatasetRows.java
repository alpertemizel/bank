package com.demir.testhub.dataset;

import java.util.List;
import java.util.Map;

/**
 * Senaryo motorunun bir veri setinden ihtiyaç duyduğu her şey: adı (sonuçta görünür), sütunları (adımların
 * istediği sütunlar var mı?) ve satırları (her biri bir iterasyon).
 */
public record DatasetRows(Long id, String name, List<String> columns, List<Map<String, String>> rows) {

    public DatasetRef ref() {
        return new DatasetRef(id, name, columns, rows.size());
    }
}
