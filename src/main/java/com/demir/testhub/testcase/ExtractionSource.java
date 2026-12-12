package com.demir.testhub.testcase;

/** Değişkenin yanıtın neresinden okunacağı. */
public enum ExtractionSource {
    /** JSON gövdeden; expression = JSONPath, ör. $.data.paymentId */
    JSON_PATH,
    /** Yanıt başlığından; expression = başlık adı, ör. Location */
    HEADER
}
