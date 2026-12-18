package com.demir.mockbank.common;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Uygulamadaki tüm controller'lar için ortak hata çevirici.
 *
 * @RestControllerAdvice: Bir controller (ya da interceptor) exception fırlattığında Spring buradaki
 * uygun @ExceptionHandler metodunu çağırır ve dönen değeri JSON yanıt olarak yazar.
 */
@RestControllerAdvice
class ErrorHandler {

    @ExceptionHandler(BankException.class)
    ResponseEntity<ApiError> handleBank(BankException e) {
        HttpHeaders headers = new HttpHeaders();
        e.getHeaders().forEach(headers::add);
        return ResponseEntity.status(e.getStatus())
                .headers(headers)
                .body(new ApiError(e.getErrorCode(), e.getMessage()));
    }

    // Gövde JSON değil ya da alan tipi yanlış (ör. "amount": "abc"). Spring'in kendi mesajı Java sınıf
    // adları içerir; kullanıcıya sade bir mesaj dönüyoruz.
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError("MALFORMED_REQUEST",
                        "İstek gövdesi okunamadı: geçerli bir JSON olmalı ve alan tipleri doğru olmalı."));
    }
}
