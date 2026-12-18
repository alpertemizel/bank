package com.demir.mockbank.common;

/**
 * Hata yanıtlarının gövdesi. Bankacılık API'lerinde yaygın biçim: makinenin okuyacağı sabit bir kod
 * ve insanın okuyacağı bir açıklama.
 *
 * <pre>{"errorCode": "INSUFFICIENT_FUNDS", "message": "Bakiye yetersiz: ..."}</pre>
 *
 * TestHub senaryolarında doğrulama "$.errorCode" üzerinden yapılır; mesaj değişebilir, kod değişmez.
 */
public record ApiError(String errorCode, String message) {
}
