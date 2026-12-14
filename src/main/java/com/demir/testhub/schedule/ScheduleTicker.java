package com.demir.testhub.schedule;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Zamanlayıcının "saati": belli aralıklarla zamanı gelmiş zamanlamaları çalıştırır.
 *
 * Neden her zamanlama için ayrı bir Spring görevi kurmuyoruz da tabloya bakıyoruz?
 * - Zamanlamalar kullanıcı tarafından eklenip silinir; tabloya bakmak, görevleri bellekte kurup sökmekten basit.
 * - Uygulama yeniden başlayınca bellekteki görevler kaybolur; tablo kalır.
 * - Uygulama birden fazla sunucuda çalışsa bile "FOR UPDATE SKIP LOCKED" sayesinde bir zamanlama bir kez çalışır.
 * Bedeli: bir zamanlama en fazla poll-interval (30 sn) kadar geç başlayabilir. Test çalıştırmak için önemsiz.
 *
 * fixedDelay: bir tur BİTTİKTEN 30 sn sonra yenisi başlar (fixedRate'te turlar üst üste binebilirdi).
 */
@Component
public class ScheduleTicker {

    private static final Logger log = LoggerFactory.getLogger(ScheduleTicker.class);

    private final ScheduleRunner runner;
    private final ScheduleProperties properties;

    public ScheduleTicker(ScheduleRunner runner, ScheduleProperties properties) {
        this.runner = runner;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${testhub.schedule.poll-interval:30s}",
            initialDelayString = "${testhub.schedule.poll-interval:30s}")
    public void tick() {
        if (!properties.enabled()) {
            return;
        }
        try {
            runner.runDue(Instant.now());
        } catch (RuntimeException e) {
            // Ör. veritabanına o an ulaşılamadı. Turu bırakıp bir sonrakini bekliyoruz; zamanlayıcı ölmesin.
            log.error("Zamanlayıcı turu başarısız", e);
        }
    }
}
