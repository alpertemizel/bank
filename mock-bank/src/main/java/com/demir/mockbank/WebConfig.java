package com.demir.mockbank;

import com.demir.mockbank.admin.FlakyInterceptor;
import com.demir.mockbank.auth.BearerAuthInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Interceptor'ların hangi adreslere, hangi sırayla uygulanacağı.
 *
 * Sıra önemli: önce kimlik (token yoksa 401), sonra FLAKY (503). Token'sız bir istek FLAKY sayacını
 * ilerletmesin diye.
 *
 * /oauth/token, /admin/** ve /openapi.json token istemez.
 */
@Configuration
class WebConfig implements WebMvcConfigurer {

    private final BearerAuthInterceptor bearerAuthInterceptor;
    private final FlakyInterceptor flakyInterceptor;

    WebConfig(BearerAuthInterceptor bearerAuthInterceptor, FlakyInterceptor flakyInterceptor) {
        this.bearerAuthInterceptor = bearerAuthInterceptor;
        this.flakyInterceptor = flakyInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(bearerAuthInterceptor).addPathPatterns("/api/**");
        registry.addInterceptor(flakyInterceptor).addPathPatterns("/api/**");
    }
}
