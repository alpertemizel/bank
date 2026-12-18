package com.demir.testhub.auth;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.PublicEndpoint;
import com.demir.testhub.access.SignedIn;
import com.demir.testhub.access.SignedInUser;
import com.demir.testhub.common.ForbiddenException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Giriş, çıkış, ilk kurulum ve kendi şifresini değiştirme: /api/auth */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AccessService accessService;
    private final SecurityContextRepository contextRepository;

    public AuthController(AuthService authService, AccessService accessService,
                          SecurityContextRepository contextRepository) {
        this.authService = authService;
        this.accessService = accessService;
        this.contextRepository = contextRepository;
    }

    /** Ekran açılışta sorar. Giriş yapılmamışsa da 200 döner (user: null); CSRF çerezi de bu yanıtla gelir. */
    @GetMapping("/session")
    @PublicEndpoint
    public SessionResponse session() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SignedInUser user) {
            return response(user);
        }
        return new SessionResponse(authService.setupRequired(), null);
    }

    @PostMapping("/login")
    @PublicEndpoint
    public SessionResponse login(@Valid @RequestBody AuthRequests.Login body, HttpServletRequest request,
                                 HttpServletResponse response) {
        return open(authService.login(body.username(), body.password(), request.getRemoteAddr()), request, response);
    }

    /**
     * İlk sistem yöneticisi. Hiç kullanıcı yokken herkes çağırabildiği için yalnızca TestHub'ın çalıştığı
     * bilgisayardan kabul edilir; yoksa sunucuya kurulum ile ilk giriş arasında adresi bilen biri yönetici olabilirdi.
     */
    @PostMapping("/setup")
    @PublicEndpoint
    public SessionResponse setup(@Valid @RequestBody AuthRequests.Setup body, HttpServletRequest request,
                                 HttpServletResponse response) {
        if (!isLocal(request)) {
            throw new ForbiddenException("İlk yönetici yalnızca TestHub'ın çalıştığı bilgisayardan oluşturulabilir. "
                    + "Sunucuda TESTHUB_ADMIN_PASSWORD ortam değişkenini kullanın.");
        }
        return open(authService.createFirstAdmin(body.username(), body.displayName(), body.password(), false),
                request, response);
    }

    @PostMapping("/password")
    @SignedIn(token = false, beforePasswordChange = true)
    public SessionResponse changePassword(@Valid @RequestBody AuthRequests.ChangePassword body,
                                          HttpServletRequest request, HttpServletResponse response) {
        return open(authService.changePassword(body.currentPassword(), body.newPassword()), request, response);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SignedIn(token = false, beforePasswordChange = true)
    public void logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    /** Kullanıcıyı oturuma yazar. */
    private SessionResponse open(SignedInUser user, HttpServletRequest request, HttpServletResponse response) {
        // Girişte oturum numarası değişir (session fixation önlemi): girişten önce bilinen bir numara işe yaramaz.
        request.getSession(true);
        request.changeSessionId();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(AccountFilter.authentication(user));
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        return response(user);
    }

    private SessionResponse response(SignedInUser user) {
        return new SessionResponse(false, new SessionResponse.User(user.id(), user.username(), user.displayName(),
                user.admin(), user.mustChangePassword(), accessService.rolesOf(user)));
    }

    private static boolean isLocal(HttpServletRequest request) {
        // Bu başlıklar varsa istek bir vekil sunucudan (proxy) geçmiş; görünen adres asıl kullanıcının değil.
        if (request.getHeader("X-Forwarded-For") != null || request.getHeader("Forwarded") != null) {
            return false;
        }
        try {
            // getRemoteAddr hep bir IP verir; getByName burada DNS sorgusu yapmaz.
            return InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
