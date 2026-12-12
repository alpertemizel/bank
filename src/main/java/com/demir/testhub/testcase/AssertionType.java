package com.demir.testhub.testcase;

/**
 * Doğrulamanın yanıtın neresine baktığı.
 *
 * enum: değeri yalnızca burada sayılanlardan biri olabilen tip. JSON'da adıyla yazılır ("STATUS").
 * Bilinmeyen bir değer gelirse Spring isteği 400 ile reddeder.
 */
public enum AssertionType {
    /** HTTP durum kodu, ör. 200. */
    STATUS,
    /** Yanıt süresi (milisaniye). */
    RESPONSE_TIME,
    /** Bir yanıt başlığı; target = başlık adı. */
    HEADER,
    /** JSON gövdedeki bir alan; target = JSONPath ifadesi, ör. $.data.status */
    JSON_PATH,
    /** Gövdenin tamamı (metin olarak). */
    BODY
}
