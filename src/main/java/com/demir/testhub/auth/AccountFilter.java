package com.demir.testhub.auth;

import com.demir.testhub.access.SignedInUser;
import com.demir.testhub.common.ProblemWriter;
import com.demir.testhub.token.ApiTokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * İsteği atanı belirler:
 * - "Authorization: Bearer thb_..." başlığı varsa erişim anahtarının sahibi (oturum çerezine bakılmaz).
 * - Yoksa oturumdaki kullanıcı, veritabanındaki güncel haliyle. Hesap kapatıldıysa ya da şifre değiştiyse oturum düşer.
 *
 * @Component DEĞİL: öyle olsaydı Spring Boot onu güvenlik zincirinin dışında bir kez daha kaydederdi.
 */
class AccountFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final AuthService authService;
    private final ApiTokenService apiTokenService;
    private final ProblemWriter problemWriter;

    AccountFilter(AuthService authService, ApiTokenService apiTokenService, ProblemWriter problemWriter) {
        this.authService = authService;
        this.apiTokenService = apiTokenService;
        this.problemWriter = problemWriter;
    }

    static boolean hasBearer(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        return header != null && header.regionMatches(true, 0, BEARER, 0, BEARER.length());
    }

    static Authentication authentication(SignedInUser user) {
        // Yetki listesi (authorities) boş: yetkiler Spring Security'nin rollerinden değil AccessService'ten gelir.
        return UsernamePasswordAuthenticationToken.authenticated(user, null, List.of());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (hasBearer(request)) {
            String token = request.getHeader(HttpHeaders.AUTHORIZATION).substring(BEARER.length()).trim();
            Optional<SignedInUser> owner = apiTokenService.authenticate(token);
            if (owner.isEmpty()) {
                problemWriter.write(response, HttpStatus.UNAUTHORIZED, "Erişim anahtarı geçersiz ya da süresi dolmuş");
                return;
            }
            setUser(owner.get());
        } else {
            Authentication current = SecurityContextHolder.getContext().getAuthentication();
            if (current != null && current.getPrincipal() instanceof SignedInUser user) {
                authService.refresh(user).ifPresentOrElse(AccountFilter::setUser, () -> {
                    SecurityContextHolder.clearContext();
                    HttpSession session = request.getSession(false);
                    if (session != null) {
                        session.invalidate();
                    }
                });
            }
        }
        chain.doFilter(request, response);
    }

    private static void setUser(SignedInUser user) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication(user));
        SecurityContextHolder.setContext(context);
    }
}
