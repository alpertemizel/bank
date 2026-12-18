package com.demir.mockbank.admin;

import com.demir.mockbank.common.BankException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * FLAKY modunda /api altındaki GET isteklerini dönüşümlü olarak 503 ile reddeder.
 *
 * Yalnızca GET: tekrar denemenin güvenli olduğu istekler. TestHub POST gibi finansal istekleri zaten
 * otomatik tekrarlamaz; onları bozmak gösterilecek bir şey katmazdı.
 */
@Component
public class FlakyInterceptor implements HandlerInterceptor {

    private final ModeState modeState;

    public FlakyInterceptor(ModeState modeState) {
        this.modeState = modeState;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("GET".equals(request.getMethod()) && modeState.shouldFailNow()) {
            // Retry-After: "1 saniye sonra tekrar dene". TestHub bu süreye uyar.
            throw new BankException(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    "Servis geçici olarak kullanılamıyor (FLAKY modu). Biraz sonra tekrar deneyin.")
                    .withHeader(HttpHeaders.RETRY_AFTER, "1");
        }
        return true;
    }
}
