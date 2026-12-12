package com.demir.testhub.testcase;

/**
 * Yanıttan değer çekip değişkene yazma kuralı. Ör. {variable: "paymentId", source: JSON_PATH, expression: "$.id"}
 * Çekilen değer sonraki isteklerde {{paymentId}} olarak kullanılabilir (senaryolar, 4. hafta).
 */
public record Extraction(String variable, ExtractionSource source, String expression) {
}
