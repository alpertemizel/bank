package com.demir.testhub.common;

/**
 * İstenen kayıt yok → HTTP 404. Her özellik (project, environment...) bunu kullanabilir,
 * bu yüzden "common" paketinde duruyor.
 *
 * RuntimeException'dan türediği için "unchecked": metot imzasına throws yazmak gerekmez.
 */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
