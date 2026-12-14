package com.demir.testhub.common;

/**
 * Sınır dolu, istek şimdilik kabul edilemiyor (ör. aynı anda çok fazla çalıştırma var) → HTTP 429.
 * 429 Too Many Requests: "isteğin bozuk değil, biraz sonra tekrar dene" anlamına gelir.
 */
public class TooManyRequestsException extends RuntimeException {

    public TooManyRequestsException(String message) {
        super(message);
    }
}
