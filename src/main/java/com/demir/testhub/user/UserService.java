package com.demir.testhub.user;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.token.ApiTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Kullanıcı yönetimi (yalnızca sistem yöneticisi):
 * - Kullanıcı silinmez, kapatılır; kullanıcı adı değişmez (denetim kaydı hep aynı kişiyi göstersin).
 * - Yöneticinin belirlediği şifreyi kullanıcı ilk girişte değiştirir: şifreyi yalnızca sahibi bilsin.
 * - En az bir açık sistem yöneticisi kalmalı; yoksa kimse kullanıcı yönetemezdi.
 */
@Service
@Transactional
public class UserService {

    private final AppUserRepository userRepository;
    private final ApiTokenRepository apiTokenRepository;
    private final Passwords passwords;
    private final AuditService auditService;

    public UserService(AppUserRepository userRepository, ApiTokenRepository apiTokenRepository, Passwords passwords,
                       AuditService auditService) {
        this.userRepository = userRepository;
        this.apiTokenRepository = apiTokenRepository;
        this.passwords = passwords;
        this.auditService = auditService;
    }

    /** "Ayse " → "ayse". Locale.ROOT: Türkçe kurallarla "I" harfi "ı" olurdu. */
    public static String normalize(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public List<UserResponse> findAll() {
        return userRepository.findAllByOrderByUsername().stream().map(UserResponse::from).toList();
    }

    public UserResponse create(UserRequests.Create request) {
        String username = normalize(request.username());
        if (userRepository.existsByUsername(username)) {
            throw new ConflictException("Bu kullanıcı adı zaten var: " + username);
        }
        AppUser user = userRepository.save(new AppUser(username, request.displayName().trim(), request.admin(),
                passwords.hash(request.password(), username), true));
        audit(AuditAction.CREATE, user, request.admin() ? "Sistem yöneticisi" : null);
        return UserResponse.from(user);
    }

    public UserResponse update(Long id, UserRequests.Update request) {
        userRepository.lockTable();
        AppUser user = getUser(id);
        boolean losesAdmin = user.isAdmin() && user.isEnabled() && !(request.admin() && request.enabled());
        if (losesAdmin && userRepository.countByAdminTrueAndEnabledTrue() <= 1) {
            throw new ConflictException("Son sistem yöneticisi kapatılamaz ve yetkisi alınamaz. Önce başka birini "
                    + "sistem yöneticisi yapın.");
        }
        String displayName = request.displayName().trim();
        String changes = new Changes()
                .add("Ad", user.getDisplayName(), displayName)
                .add("Sistem yöneticisi", yesNo(user.isAdmin()), yesNo(request.admin()))
                .add("Açık", yesNo(user.isEnabled()), yesNo(request.enabled()))
                .summary();
        user.setDisplayName(displayName);
        user.setAdmin(request.admin());
        user.setEnabled(request.enabled());
        audit(AuditAction.UPDATE, user, changes);
        return UserResponse.from(user);
    }

    /**
     * Şifresini unutan (ya da hesabı ele geçirilen) kullanıcıya yeni şifre. Açık oturumları kapanır
     * (passwordChangedAt) ve erişim anahtarları silinir.
     */
    public UserResponse resetPassword(Long id, String password) {
        AppUser user = getUser(id);
        user.changePassword(passwords.hash(password, user.getUsername()), true);
        int tokens = apiTokenRepository.deleteAllOf(id);
        audit(AuditAction.PASSWORD_CHANGE, user, "Yönetici sıfırladı; silinen erişim anahtarı: " + tokens);
        return UserResponse.from(user);
    }

    private void audit(AuditAction action, AppUser user, String details) {
        auditService.record(null, action, AuditTargetType.USER, user.getId(), user.getUsername(), details);
    }

    private static String yesNo(boolean value) {
        return value ? "evet" : "hayır";
    }

    private AppUser getUser(Long id) {
        return userRepository.findById(id).orElseThrow(() -> new NotFoundException("Kullanıcı bulunamadı: " + id));
    }
}
