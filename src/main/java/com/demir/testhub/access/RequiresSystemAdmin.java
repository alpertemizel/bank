package com.demir.testhub.access;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Yalnızca sistem yöneticisi, yalnızca tarayıcı oturumuyla (erişim anahtarıyla değil). */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiresSystemAdmin {
}
