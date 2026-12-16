package com.demir.testhub.dataset;

import java.util.List;
import java.util.Map;

/**
 * Bir veri setinin içeriği: sütun adları (sırasıyla), sütun türleri ve satırlar.
 *
 * Her satırda her sütun vardır (boş hücre ""), anahtarlar sütun sırasıyladır. columnTypes'ta da her sütun vardır
 * (yazılmayan TEXT). Bu hale DatasetRules.normalize getirir; kaydetme, içe aktarma (CSV/JSON) ve çalıştırma hep bu
 * hali kullanır.
 *
 * İçe aktarma önizlemesinin (POST /api/datasets/parse) yanıtı da budur: ekran tabloyu doldurur, kullanıcı
 * düzeltip kaydeder. JSON'dan aktarılan sayı ve true/false sütunlarının türü kendiliğinden NUMBER / BOOLEAN olur.
 */
public record DatasetContent(List<String> columns, Map<String, ColumnType> columnTypes,
                             List<Map<String, String>> rows) {
}
