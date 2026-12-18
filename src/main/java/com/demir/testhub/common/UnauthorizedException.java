package com.demir.testhub.common;

/** İsteği atanın kim olduğu bilinmiyor: giriş yapılmamış ya da giriş bilgileri yanlış → 401 Unauthorized. */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
