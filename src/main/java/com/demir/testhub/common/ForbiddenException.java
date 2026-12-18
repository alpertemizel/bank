package com.demir.testhub.common;

/** Kullanıcı tanınıyor ama bu işleme yetkisi yok → 403 Forbidden. (Tanınmıyorsa 401, bkz. UnauthorizedException.) */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
