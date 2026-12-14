package com.demir.testhub.history;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

/**
 * Çalıştırma geçmişinin saklama ayarları: application.yml'daki "testhub.history" bölümü.
 *
 * Geçmiş kayıtları (run_record) istek/yanıtların tamamını tutar; hiç silinmezse veritabanı sürekli büyür.
 * Bu yüzden belli bir yaştan eski kayıtlar her gece silinir (bkz. RunHistoryCleanup).
 * Denetim kaydı (audit_event) bu kurala TABİ DEĞİL: o yalnızca eklenebilir ve hiç silinmez.
 *
 * @param retention   Kayıtlar kaç gün saklanır. Varsayılan 90 gün. En az 1 gün.
 *                    {@code @DurationUnit(DAYS)}: YAML'da birimsiz "90" yazılırsa 90 GÜN anlaşılır. Bu olmasaydı
 *                    Spring birimsiz sayıyı milisaniye sayardı ve "90" yazan biri tüm geçmişi silerdi.
 *                    "12h", "2d" gibi birimli değerler de geçerlidir.
 * @param cleanupCron Temizliğin ne zaman çalışacağı (cron ifadesi). Varsayılan her gece 03:30.
 *                    "-" yazılırsa otomatik temizlik kapanır.
 */
@ConfigurationProperties("testhub.history")
public record HistoryProperties(@DurationUnit(ChronoUnit.DAYS) Duration retention, String cleanupCron) {

    public static final Duration DEFAULT_RETENTION = Duration.ofDays(90);
    public static final String DEFAULT_CLEANUP_CRON = "0 30 3 * * *";

    public HistoryProperties {
        retention = retention == null ? DEFAULT_RETENTION : retention;
        cleanupCron = cleanupCron == null || cleanupCron.isBlank() ? DEFAULT_CLEANUP_CRON : cleanupCron;
        // Yanlış bir ayar (ör. "0" ya da "1h") geçmişin neredeyse tamamını silebilir. Uygulamanın hiç
        // açılmaması, sessizce veri silmesinden iyidir; bu yüzden burada hata veriyoruz.
        if (retention.compareTo(Duration.ofDays(1)) < 0) {
            throw new IllegalArgumentException(
                    "testhub.history.retention en az 1 gün olmalı (verilen: " + retention + ")");
        }
    }
}
