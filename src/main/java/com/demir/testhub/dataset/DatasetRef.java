package com.demir.testhub.dataset;

import java.util.List;

/**
 * Başka bir kaydın (senaryo, çalıştırma sonucu) içinde veri setine kısa başvuru: "Transfer verileri · 6 satır".
 *
 * @param columns sütun adları; senaryo ekranı adımların istediği sütunlarla karşılaştırır
 */
public record DatasetRef(Long id, String name, List<String> columns, int rowCount) {
}
