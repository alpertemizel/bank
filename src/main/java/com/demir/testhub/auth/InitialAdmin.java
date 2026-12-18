package com.demir.testhub.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Sunucuya kurulum: hiç kullanıcı yoksa ve TESTHUB_ADMIN_PASSWORD verilmişse ilk sistem yöneticisini açılışta
 * oluşturur. Şifre bir ayar dosyasından geldiği için ilk girişte değiştirilmesi istenir.
 *
 * ApplicationRunner: uygulama açılırken bir kez çalışan kod.
 */
@Component
class InitialAdmin implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InitialAdmin.class);

    private final AuthService authService;
    private final AuthProperties properties;

    InitialAdmin(AuthService authService, AuthProperties properties) {
        this.authService = authService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!authService.setupRequired()) {
            return;
        }
        if (properties.adminPassword() == null || properties.adminPassword().isBlank()) {
            log.warn("Henüz kullanıcı yok. TestHub'ı bu bilgisayardan açıp ilk yöneticiyi oluşturun "
                    + "(sunucuda: TESTHUB_ADMIN_PASSWORD).");
            return;
        }
        authService.createFirstAdmin(properties.adminUsername(), "Sistem Yöneticisi", properties.adminPassword(), true);
        log.info("İlk sistem yöneticisi oluşturuldu: {}", properties.adminUsername());
    }
}
