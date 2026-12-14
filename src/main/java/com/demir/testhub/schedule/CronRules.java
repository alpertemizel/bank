package com.demir.testhub.schedule;

import com.demir.testhub.common.BadRequestException;
import org.springframework.scheduling.support.CronExpression;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Cron ifadesiyle ilgili kurallar ve hesaplar.
 *
 * Cron: "ne zaman çalışsın?" sorusunu alanlarla yazmanın yaygın yolu. Spring'in biçimi 6 alanlıdır:
 * <pre>
 *   saniye dakika saat gün ay haftanın-günü
 *   0      0      2    *   *  *          → her gün 02:00:00
 *   0      30     8    *   *  MON-FRI    → hafta içi her gün 08:30
 *   0      0      0/6  *   *  *          → 6 saatte bir (00, 06, 12, 18)
 * </pre>
 * Linux crontab'dan alışık olunan 5 alanlı biçim (saniyesiz) de kabul edilir; başına "0 " eklenir.
 * "@daily", "@hourly" gibi kısaltmalar da Spring tarafından tanınır.
 *
 * Hesaplar her zaman bir saat dilimine göre yapılır: "her gün 02:00" İstanbul'da başka, UTC'de başka andır.
 */
final class CronRules {

    /** En kısa aralık kontrolü için bakılan ardışık çalışma sayısı. */
    private static final int INTERVAL_SAMPLES = 50;

    private CronRules() {
    }

    /** Fazla boşlukları atar, 5 alanlıysa saniye alanını ekler. Saklanan biçim budur. */
    static String normalize(String expression) {
        String trimmed = expression == null ? "" : expression.trim().replaceAll("\\s+", " ");
        if (trimmed.isEmpty()) {
            throw new BadRequestException("Cron ifadesi boş olamaz");
        }
        if (!trimmed.startsWith("@") && trimmed.split(" ").length == 5) {
            return "0 " + trimmed;
        }
        return trimmed;
    }

    static CronExpression parse(String normalized) {
        try {
            return CronExpression.parse(normalized);
        } catch (IllegalArgumentException e) {
            // Spring'in mesajı İngilizce ama hangi alanın hatalı olduğunu söylüyor; kullanıcıya iletiyoruz.
            throw new BadRequestException("Geçersiz cron ifadesi '" + normalized + "': " + e.getMessage());
        }
    }

    static ZoneId zone(String timeZone) {
        try {
            return ZoneId.of(timeZone.trim());
        } catch (DateTimeException e) {
            throw new BadRequestException("Geçersiz saat dilimi: '" + timeZone + "' (ör. Europe/Istanbul, UTC)");
        }
    }

    /** "from" anından SONRAKİ ilk çalışma anı; ifade bir daha hiç çalışmayacaksa null (ör. 30 Şubat). */
    static Instant next(CronExpression cron, ZoneId zone, Instant from) {
        ZonedDateTime next = cron.next(from.atZone(zone));
        return next == null ? null : next.toInstant();
    }

    /** Sonraki "count" çalışma anı (önizleme için). Daha azı olabilir. */
    static List<Instant> upcoming(CronExpression cron, ZoneId zone, Instant from, int count) {
        List<Instant> result = new ArrayList<>();
        Instant cursor = from;
        while (result.size() < count) {
            cursor = next(cron, zone, cursor);
            if (cursor == null) {
                break;
            }
            result.add(cursor);
        }
        return result;
    }

    /**
     * Zamanlama kaydedilebilir mi? En az bir kez çalışmalı ve iki çalışma arası minInterval'dan kısa olmamalı.
     * Aralık kuralını yaklaşık denetliyoruz: sonraki 50 çalışmaya bakmak "0 0,1 2 * * *" (02:00 ve 02:01)
     * gibi sık ifadeleri yakalamaya yeter.
     */
    static void check(CronExpression cron, ZoneId zone, Instant now, Duration minInterval) {
        List<Instant> runs = upcoming(cron, zone, now, INTERVAL_SAMPLES);
        if (runs.isEmpty()) {
            throw new BadRequestException("Bu cron ifadesi hiçbir zaman çalışmıyor");
        }
        for (int i = 1; i < runs.size(); i++) {
            Duration gap = Duration.between(runs.get(i - 1), runs.get(i));
            if (gap.compareTo(minInterval) < 0) {
                throw new BadRequestException("Zamanlama çok sık: iki çalışma arası en az "
                        + minInterval.toMinutes() + " dakika olmalı (bu ifadede " + describe(gap) + ")");
            }
        }
    }

    private static String describe(Duration gap) {
        return gap.toMinutes() > 0 ? gap.toMinutes() + " dakika" : gap.toSeconds() + " saniye";
    }
}
