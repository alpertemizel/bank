package com.demir.testhub.dataset;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Bir veri setinin tamamı (tablo düzenleyicisi için).
 *
 * @param rows   her satırda her sütun var, sütun sırasıyla
 * @param usedBy bu veri setini kullanan senaryoların adları; doluysa veri seti silinemez
 */
public record DatasetResponse(
        Long id,
        String name,
        String description,
        List<String> columns,
        Map<String, ColumnType> columnTypes,
        List<Map<String, String>> rows,
        List<String> usedBy,
        Instant createdAt,
        Instant updatedAt
) {
}
