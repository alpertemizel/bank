package com.demir.testhub.access;

import com.demir.testhub.common.ForbiddenException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.common.UnauthorizedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * "İsteği atan kullanıcı bunu yapabilir mi?" sorusunun tek cevap noktası.
 *
 * Kurallar:
 * - Sistem yöneticisi her API'de yönetici sayılır.
 * - Erişim anahtarı (CI) sahibinin yetkisiyle çalışır ama yalnızca görebilir ve çalıştırabilir: sızan bir anahtarla
 *   test silinemesin, ortam şifresi değiştirilemesin.
 * - Göremediği kayıt için 404 (var olduğu da anlaşılmasın), görüp değiştiremediği için 403.
 *
 * Zamanlayıcı bu sınıfı kullanmaz (ortada bir kullanıcı yok); yetki, zamanlama kaydedilirken denetlenir.
 */
@Service
@Transactional(readOnly = true)
public class AccessService {

    private final AccessRepository accessRepository;

    public AccessService(AccessRepository accessRepository) {
        this.accessRepository = accessRepository;
    }

    /** İsteği atan kullanıcı; giriş yapılmamışsa 401. */
    public SignedInUser user() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SignedInUser user) {
            return user;
        }
        throw new UnauthorizedException("Oturum açmanız gerekiyor");
    }

    /** Verilen kullanıcının API'lerdeki rolleri (sistem yöneticisinin yetkisi bunlardan gelmez). */
    public Map<Long, ProjectRole> rolesOf(SignedInUser user) {
        return accessRepository.rolesOf(user.id());
    }

    /** Listeleri süzmek için görülebilen API'ler. */
    public ProjectScope visibleProjects() {
        SignedInUser user = user();
        return user.admin() ? new ProjectScope(true, Set.of()) : new ProjectScope(false, rolesOf(user).keySet());
    }

    /** Adı geçen API'lerin HEPSİNDE bu yetki yoksa hata. Kaydedilecek yeni içerik için servisler çağırır. */
    public void require(Collection<Long> projectIds, Permission permission) {
        for (Long projectId : projectIds) {
            check(Set.of(projectId), permission, AccessTarget.PROJECT.notFoundMessage(projectId));
        }
    }

    /** Numarası bilinen bir kayıt için: adresteki (AccessInterceptor) ya da istek gövdesindeki. */
    public void require(AccessTarget target, Long id, Permission permission) {
        if (target == AccessTarget.ANY_PROJECT) {
            requireAny(permission);
            return;
        }
        Set<Long> projectIds = accessRepository.projectsOf(target, id)
                .orElseThrow(() -> new NotFoundException(target.notFoundMessage(id)));
        if (target == AccessTarget.DATASET && projectIds.isEmpty()) {
            requireAny(permission);
            return;
        }
        check(projectIds, permission, target.notFoundMessage(id));
    }

    private void requireAny(Permission permission) {
        SignedInUser user = user();
        requireTokenAllows(user, permission);
        if (!user.admin() && rolesOf(user).values().stream().noneMatch(role -> role.allows(permission))) {
            throw new ForbiddenException("Bu işlem için en az bir API'de yetkiniz olmalı");
        }
    }

    private void check(Set<Long> projectIds, Permission permission, String notFoundMessage) {
        SignedInUser user = user();
        if (!user.admin()) {
            Map<Long, ProjectRole> roles = rolesOf(user);
            if (projectIds.isEmpty() || !roles.keySet().containsAll(projectIds)) {
                throw new NotFoundException(notFoundMessage);
            }
            Set<ProjectRole> tooLow = projectIds.stream().map(roles::get)
                    .filter(role -> !role.allows(permission)).collect(Collectors.toSet());
            if (!tooLow.isEmpty()) {
                throw new ForbiddenException("Bu işlem için yetkiniz yok (rolünüz: "
                        + tooLow.stream().sorted().map(ProjectRole::label).collect(Collectors.joining(", ")) + ")");
            }
        }
        requireTokenAllows(user, permission);
    }

    private static void requireTokenAllows(SignedInUser user, Permission permission) {
        if (user.viaToken() && permission.compareTo(Permission.RUN) > 0) {
            throw new ForbiddenException("Erişim anahtarıyla yalnızca görüntüleme ve çalıştırma yapılabilir");
        }
    }
}
