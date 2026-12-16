package com.demir.testhub.dataset;

import java.time.Instant;
import java.util.List;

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
        int rowCount,
        List<String> usedBy,
        Instant updatedAt
) {
}
