package com.demir.testhub.schedule;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.ZoneId;

/**
 * Zamanlanmış çalıştırma ayarları: application.yml'daki "testhub.schedule" bölümü.
 *
 * Zamanlayıcının ne sıklıkla tabloya baktığı (poll-interval) burada değil, doğrudan ScheduleTicker'daki
 * {@code @Scheduled} ifadesinde okunur; Spring o değeri uygulama açılırken kendisi çözer.
 *
 * @param enabled         false: zamanlayıcı hiçbir zamanlamayı çalıştırmaz (zamanlamalar yine oluşturulabilir).
 *                        Testlerde ve bakım sırasında kapatmak için.
 * @param minInterval     iki çalışma arasındaki en kısa süre. "Her saniye" gibi bir ifade hedef servisi
 *                        boğmasın, geçmişi doldurmasın diye. Varsayılan 5 dakika.
 * @param defaultTimeZone istekte saat dilimi verilmezse kullanılan dilim
 * @param maxRunsPerTick  bir turda en fazla kaç zamanlama çalıştırılır; kalanlar bir sonraki tura kalır
 */
@ConfigurationProperties("testhub.schedule")
public record ScheduleProperties(Boolean enabled, Duration minInterval, String defaultTimeZone, Integer maxRunsPerTick) {

    public static final Duration DEFAULT_MIN_INTERVAL = Duration.ofMinutes(5);
    public static final String DEFAULT_TIME_ZONE = "Europe/Istanbul";

    public ScheduleProperties {
        enabled = enabled == null || enabled;
        minInterval = minInterval == null ? DEFAULT_MIN_INTERVAL : minInterval;
        defaultTimeZone = defaultTimeZone == null || defaultTimeZone.isBlank() ? DEFAULT_TIME_ZONE : defaultTimeZone;
        maxRunsPerTick = maxRunsPerTick == null ? 20 : maxRunsPerTick;
        if (minInterval.compareTo(Duration.ofMinutes(1)) < 0) {
            throw new IllegalArgumentException(
                    "testhub.schedule.min-interval en az 1 dakika olmalı (verilen: " + minInterval + ")");
        }
        if (maxRunsPerTick < 1) {
            throw new IllegalArgumentException("testhub.schedule.max-runs-per-tick en az 1 olmalı");
        }
        // Geçersiz bir saat dilimi uygulama açılırken fark edilsin (ZoneId.of hata fırlatır).
        ZoneId.of(defaultTimeZone);
    }
}
