package com.demir.testhub.common;

/**
 * İstek anlamca hatalı (ör. yüklenen dosya geçerli bir OpenAPI tanımı değil) → HTTP 400.
 *
 * Basit alan kuralları (@NotBlank, @Size) zaten @Valid ile 400 döner; bu sınıf,
 * ancak servis içinde anlaşılabilen hatalar için.
 */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
