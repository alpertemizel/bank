package com.demir.testhub.history;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Saklama süresi dolan çalıştırma kayıtlarını her gece siler.
 *
 * @Scheduled: Spring bu metodu kendi zamanlayıcısıyla, verilen cron ifadesine göre çağırır (uygulamanın
 * içinde çalışan bir "cron job"). Çalışması için TestHubApplication'daki @EnableScheduling gerekir.
 * Cron ifadesi 6 alanlıdır: saniye dakika saat gün ay haftanın-günü. "0 30 3 * * *" = her gün 03:30:00.
 * "${...}" ile ifade application.yml'dan okunur; "-" verilirse Spring bu görevi hiç kurmaz.
 *
 * Zamanlama bu sınıfta, iş RunHistoryService'te; test bu metodu beklemeden doğrudan çağırabilir.
 */
@Component
public class RunHistoryCleanup {

    private static final Logger log = LoggerFactory.getLogger(RunHistoryCleanup.class);

    private final RunHistoryService runHistoryService;
    private final HistoryProperties properties;

    public RunHistoryCleanup(RunHistoryService runHistoryService, HistoryProperties properties) {
        this.runHistoryService = runHistoryService;
        this.properties = properties;
    }

    @Scheduled(cron = "${testhub.history.cleanup-cron:" + HistoryProperties.DEFAULT_CLEANUP_CRON + "}")
    public void purgeExpired() {
        Instant cutoff = Instant.now().minus(properties.retention());
        // Zamanlanmış görevde fırlayan hata kimseye gösterilmez (ekran yok); log'a yazıp sonraki geceyi bekleriz.
        try {
            int deleted = runHistoryService.purgeOlderThan(cutoff, properties.retention());
            log.info("Çalıştırma geçmişi temizliği: {} öncesi {} kayıt silindi", cutoff, deleted);
        } catch (RuntimeException e) {
            log.error("Çalıştırma geçmişi temizliği başarısız", e);
        }
    }
}
