package com.demir.testhub.access;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** AccessInterceptor'ı tüm adreslere bağlar. */
@Configuration
public class AccessConfig implements WebMvcConfigurer {

    private final AccessInterceptor accessInterceptor;

    public AccessConfig(AccessInterceptor accessInterceptor) {
        this.accessInterceptor = accessInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(accessInterceptor);
    }
}
