package com.demir.testhub.testcase;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Yanıttan değer çekip değişkene yazma kuralı. Ör. {variable: "paymentId", source: JSON_PATH, expression: "$.id"}
 * Çekilen değer sonraki isteklerde {{paymentId}} olarak kullanılabilir (senaryolar, 4. hafta).
 *
 * @param optional isteğe bağlı mı (Faz 5b-2). Normalde değer yanıtta yoksa test kalır. İsteğe bağlıysa test
 *                 kalmaz, değişken boş kalır. Örnek: transfer başarılıysa yanıtta transactionId var, reddedildiyse
 *                 yok; veri setinin hem olumlu hem olumsuz satırlarını tek test taşıyabilsin diye.
 *                 Yalnızca true saklanır, kapalıyken alan hiç yazılmaz (null). Böylece bu özellikten önceki testlerin
 *                 JSON'u değişmez; çalıştırma anlık görüntüleri arasında sahte bir "değişti" farkı çıkmaz.
 */
public record Extraction(String variable, ExtractionSource source, String expression,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Boolean optional) {

    /**
     * null (eski kayıtlar, alanı göndermeyen istemciler) kapalı demektir. Adı bilerek "isOptional" değil: Jackson
     * "is..." ile başlayan metodu da alan sanıp JSON'a "optional": false yazardı.
     */
    public boolean allowsMissing() {
        return Boolean.TRUE.equals(optional);
    }
}
