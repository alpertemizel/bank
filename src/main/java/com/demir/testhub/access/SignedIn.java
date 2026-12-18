package com.demir.testhub.access;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Giriş yapan herkes çağırabilir: ya yanıt zaten kullanıcının görebildikleriyle sınırlanıyor (listeler) ya da uç
 * kimsenin verisine dokunmuyor (formül denetimi, kendi hesabı).
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface SignedIn {

    /** false: erişim anahtarıyla çağrılamaz, yalnızca tarayıcı oturumu (ör. şifre değiştirme, yeni anahtar). */
    boolean token() default true;

    /** Şifresini değiştirmesi gereken kullanıcıya da açık (şifre değiştirme ve çıkış). */
    boolean beforePasswordChange() default false;
}
