package com.demir.testhub.audit;

import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * "Bu işlemi kim yapıyor?" sorusunun tek cevap noktası.
 *
 * Spring Security, isteği atan kullanıcıyı isteği işleyen thread'e bağlı SecurityContextHolder'da tutar. Arka planda
 * süren çalıştırmalarda da doludur: RunLauncher onu yeni thread'e taşır.
 */
@Component
public class CurrentActor {

    /** Giriş yapmamış biri (ör. hatalı giriş denemesi); girişten önce (V28) yazılmış eski kayıtlar da böyle. */
    public static final String ANONYMOUS = "anonim";
    /** Bir kullanıcının değil, uygulamanın kendiliğinden yaptığı işlemler (ör. gece temizliği). */
    public static final String SYSTEM = "sistem";

    public String name() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof AuthenticatedPrincipal user
                ? user.getName() : ANONYMOUS;
    }
}
