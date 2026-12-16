package com.demir.testhub.dataset;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Listede bir veri seti: satırlar yok, yalnızca sayısı. Liste her açıldığında yüzlerce satır taşınmasın.
 *
 * @param usedBy bu veri setini kullanan senaryoların adları
 */
public record DatasetSummary(
        Long id,
        String name,
        String description,
        List<String> columns,
        Map<String, ColumnType> columnTypes,
        int rowCount,
        List<String> usedBy,
        Instant updatedAt
) {
}
