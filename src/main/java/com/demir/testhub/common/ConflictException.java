package com.demir.testhub.common;

/**
 * İstek mevcut veriyle çakışıyor (ör. aynı isimde proje zaten var) → HTTP 409.
 */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
