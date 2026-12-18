package com.demir.mockbank.auth;

import com.demir.mockbank.common.BankException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * /api/** altındaki her istekte geçerli bir "Authorization: Bearer &lt;token&gt;" başlığı arar.
 *
 * HandlerInterceptor: Spring MVC'de controller metodu çalışmadan ÖNCE (preHandle) araya giren sınıf.
 * Her controller'a ayrı ayrı "token var mı" kontrolü yazmak yerine kontrol tek yerde durur.
 * Hangi adreslere uygulanacağı {@link com.demir.mockbank.WebConfig}'te belirlenir.
 */
@Component
public class BearerAuthInterceptor implements HandlerInterceptor {

    private final TokenStore tokenStore;

    public BearerAuthInterceptor(TokenStore tokenStore) {
        this.tokenStore = tokenStore;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)
                && tokenStore.isValid(header.substring(7).trim())) {
            return true; // devam: controller çalışsın
        }
        // Interceptor'dan fırlatılan exception da ErrorHandler'a gider; yanıt diğer hatalarla aynı biçimde olur.
        throw new BankException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                "Geçerli bir Bearer token gerekli. Token almak için: POST /oauth/token")
                .withHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"");
    }
}
