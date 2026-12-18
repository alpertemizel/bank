package com.demir.testhub.access;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Giriş yapmadan da çağrılır (giriş ve ilk kurulum). SecurityConfig'teki açık adresler listesinde de olmalı. */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface PublicEndpoint {
}
