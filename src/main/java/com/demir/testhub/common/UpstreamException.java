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
    private final boolean mayHaveBeenDelivered;

    /** İsteğin hedefe hiç ulaşmadığı bilinen hata (ör. token alınamadı, bağlantı kurulamadı). */
    public UpstreamException(HttpStatus status, String message) {
        this(status, message, false);
    }

    /**
     * @param mayHaveBeenDelivered istek hedefe ulaşmış ve işlenmiş OLABİLİR: bağlantı kurulup istek gönderildikten
     *                             sonra yanıt gelmedi (zaman aşımı, bağlantının kopması). Veriyi değiştiren bir istekte
     *                             (POST ödeme) işlemin yapılıp yapılmadığı bilinmez: sonuç "belirsiz"dir.
     *                             Bağlantı hiç kurulamadıysa (DNS, bağlantı reddi, TLS el sıkışması) false.
     */
    public UpstreamException(HttpStatus status, String message, boolean mayHaveBeenDelivered) {
        super(message);
        this.status = status;
        this.mayHaveBeenDelivered = mayHaveBeenDelivered;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public boolean mayHaveBeenDelivered() {
        return mayHaveBeenDelivered;
    }
}
