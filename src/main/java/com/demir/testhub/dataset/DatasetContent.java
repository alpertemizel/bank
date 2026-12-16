package com.demir.testhub.dataset;

import java.util.List;
import java.util.Map;

/**
 * Bir veri setinin içeriği: sütun adları (sırasıyla) ve satırlar.
 *
 * Her satırda her sütun vardır (boş hücre ""), anahtarlar sütun sırasıyladır. Bu hale DatasetRules.normalize
 * getirir; kaydetme, içe aktarma (CSV/JSON) ve çalıştırma hep bu hali kullanır.
 *
 * İçe aktarma önizlemesinin (POST /api/datasets/parse) yanıtı da budur: ekran tabloyu doldurur, kullanıcı
 * düzeltip kaydeder.
 */
public record DatasetContent(List<String> columns, List<Map<String, String>> rows) {
}
