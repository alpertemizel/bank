package com.demir.mockbank.common;

import org.springframework.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bir iş kuralı ihlal edildiğinde fırlatılır; {@link ErrorHandler} bunu HTTP yanıtına çevirir.
 *
 * Neden exception? Kuralı kontrol eden kod (ör. bakiye yetersiz) derinde, servis katmanında olabilir.
 * Exception fırlatınca controller'a kadar her katmanda "hata var mı" diye kontrol yazmak gerekmez.
 */
public class BankException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;
    // Yanıta eklenecek başlıklar (ör. 503'te Retry-After, 401'de WWW-Authenticate).
    private final Map<String, String> headers = new LinkedHashMap<>();

    public BankException(HttpStatus status, String errorCode, String message) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }

    /** 422 Unprocessable Content: istek biçim olarak doğru ama iş kuralına uymuyor (tutar, bakiye, döviz). */
    public static BankException unprocessable(String errorCode, String message) {
        return new BankException(HttpStatus.UNPROCESSABLE_CONTENT, errorCode, message);
    }

    /** 400 Bad Request: istek eksik ya da bozuk. */
    public static BankException badRequest(String errorCode, String message) {
        return new BankException(HttpStatus.BAD_REQUEST, errorCode, message);
    }

    /** 404 Not Found: adresteki kayıt yok. */
    public static BankException notFound(String errorCode, String message) {
        return new BankException(HttpStatus.NOT_FOUND, errorCode, message);
    }

    /** 409 Conflict: kaydın şu anki durumunda bu işlem yapılamaz (ör. zaten onaylanmış transferi onaylamak). */
    public static BankException conflict(String errorCode, String message) {
        return new BankException(HttpStatus.CONFLICT, errorCode, message);
    }

    /** Yanıta bir başlık ekler. Zincirleme yazım için kendini döner: {@code throw x.withHeader(...)}. */
    public BankException withHeader(String name, String value) {
        headers.put(name, value);
        return this;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Map<String, String> getHeaders() {
        return Map.copyOf(headers);
    }
}
