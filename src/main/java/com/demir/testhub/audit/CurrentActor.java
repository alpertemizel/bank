package com.demir.testhub.audit;

import org.springframework.stereotype.Component;

/**
 * "Bu işlemi kim yapıyor?" sorusunun tek cevap noktası.
 *
 * Kullanıcı girişi (RBAC, 6. hafta) henüz yok; şimdilik herkes "anonim". Giriş eklenince yalnızca bu sınıf
 * değişecek (Spring Security'deki oturum açmış kullanıcının adını dönecek); denetim kaydını yazan
 * hiçbir servise dokunmak gerekmeyecek.
 */
@Component
public class CurrentActor {

    public static final String ANONYMOUS = "anonim";
    /** Bir kullanıcının değil, uygulamanın kendiliğinden yaptığı işlemler (ör. gece temizliği). */
    public static final String SYSTEM = "sistem";

    public String name() {
        return ANONYMOUS;
    }
}
