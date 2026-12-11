package com.demir.testhub.common;

import org.springframework.http.HttpStatus;

/**
 * Test edilen sisteme (upstream) ulaşılamadı → HTTP 502 (Bad Gateway) veya 504 (Gateway Timeout).
 *
 * Dikkat: Hedef API'nin kendisinin 404 veya 500 dönmesi bu değildir; o normal bir sonuçtur ve
 * ekranda gösterilir. Bu exception yalnızca hiç yanıt alamadığımız durumlar için
 * (bağlantı reddedildi, zaman aşımı, TLS hatası...).
 */
public class UpstreamException extends RuntimeException {

    private final HttpStatus status;

    public UpstreamException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
