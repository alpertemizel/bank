package com.demir.testhub.auth;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.SignedInUser;
import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.UnauthorizedException;
import com.demir.testhub.user.AppUser;
import com.demir.testhub.user.AppUserRepository;
import com.demir.testhub.user.Passwords;
import com.demir.testhub.user.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Giriş, ilk kurulum ve kendi şifresini değiştirme. Oturumun (session) kendisini AuthController yönetir. */
@Service
public class AuthService {

    private final AppUserRepository userRepository;
    private final Passwords passwords;
    private final LoginThrottle throttle;
    private final AccessService accessService;
    private final AuditService auditService;

    AuthService(AppUserRepository userRepository, Passwords passwords, LoginThrottle throttle,
                AccessService accessService, AuditService auditService) {
        this.userRepository = userRepository;
        this.passwords = passwords;
        this.throttle = throttle;
        this.accessService = accessService;
        this.auditService = auditService;
    }

    /**
     * @param address isteğin geldiği IP (deneme sınırı için)
     * @throws UnauthorizedException kullanıcı yok, kapalı ya da şifre yanlış; hangisi olduğu BİLEREK söylenmez
     */
    // @Transactional DEĞİL: hatalı denemenin denetim satırı, sonra fırlatılan hatayla geri alınmasın.
    public SignedInUser login(String username, String password, String address) {
        String normalized = UserService.normalize(username);
        String key = normalized + "|" + address;
        throttle.attempt(key);
        AppUser user = userRepository.findByUsername(normalized).orElse(null);
        if (!passwords.matches(password, user) || !user.isEnabled()) {
            // Bilinmeyen ad kayda yazılmaz: insanlar bazen şifrelerini kullanıcı adı kutusuna yazar.
            auditService.record(null, AuditAction.LOGIN_FAILED, AuditTargetType.USER, user == null ? null : user.getId(),
                    user == null ? "(bilinmeyen kullanıcı)" : user.getUsername(), "Adres: " + address);
            throw new UnauthorizedException("Kullanıcı adı ya da şifre yanlış");
        }
        throttle.succeeded(key);
        auditService.recordAs(user.getUsername(), AuditAction.LOGIN, AuditTargetType.USER, user.getId(),
                user.getUsername(), "Adres: " + address);
        return SignedInUser.of(user, null);
    }

    @Transactional(readOnly = true)
    public boolean setupRequired() {
        return userRepository.count() == 0;
    }

    /** İlk sistem yöneticisi. Yalnızca hiç kullanıcı yokken; sonrasını kullanıcı yönetimi yapar. */
    @Transactional
    public SignedInUser createFirstAdmin(String username, String displayName, String password, boolean mustChange) {
        userRepository.lockTable();
        if (userRepository.count() > 0) {
            throw new ConflictException("Kurulum zaten yapılmış. Giriş yapın.");
        }
        String normalized = UserService.normalize(username);
        AppUser user = userRepository.save(new AppUser(normalized, displayName.trim(), true,
                passwords.hash(password, normalized), mustChange));
        auditService.recordAs(normalized, AuditAction.CREATE, AuditTargetType.USER, user.getId(), normalized,
                "İlk sistem yöneticisi");
        return SignedInUser.of(user, null);
    }

    /** Kullanıcının kendi şifresi. Diğer oturumları kapanır (passwordChangedAt değişir); dönen değer bu oturum için. */
    @Transactional
    public SignedInUser changePassword(String currentPassword, String newPassword) {
        AppUser user = userRepository.findById(accessService.user().id()).orElseThrow();
        // Açık bırakılmış bir oturumdan şifre denenmesin: girişteki sınırın aynısı.
        String key = user.getUsername() + "|sifre-degistirme";
        throttle.attempt(key);
        if (!passwords.matches(currentPassword, user)) {
            throw new BadRequestException("Şu anki şifreniz yanlış");
        }
        throttle.succeeded(key);
        if (currentPassword.equals(newPassword)) {
            throw new BadRequestException("Yeni şifre eskisinden farklı olmalı");
        }
        user.changePassword(passwords.hash(newPassword, user.getUsername()), false);
        auditService.record(null, AuditAction.PASSWORD_CHANGE, AuditTargetType.USER, user.getId(), user.getUsername(),
                null);
        return SignedInUser.of(user, null);
    }

    /** Oturumdaki kullanıcının güncel hali; hesabı kapatıldıysa ya da şifresi değiştiyse boş (oturum geçersiz). */
    @Transactional(readOnly = true)
    public Optional<SignedInUser> refresh(SignedInUser session) {
        return userRepository.findById(session.id())
                .filter(AppUser::isEnabled)
                .filter(user -> user.getPasswordChangedAt().equals(session.passwordChangedAt()))
                .map(user -> SignedInUser.of(user, null));
    }
}
