package com.demir.testhub.access;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * "Bu ucu çağırmak için ilgili API'lerin hepsinde şu yetki gerekir." AccessInterceptor, istek controller'a gelmeden
 * denetler. Sınıfa konursa tüm metotlarına uygulanır; metottaki, sınıftakinin yerine geçer.
 *
 * Numara adresten okunur: on = PROJECT ise {projectId} (yoksa {id}), diğerlerinde {id}.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiresPermission {

    Permission value();

    AccessTarget on() default AccessTarget.PROJECT;
}
