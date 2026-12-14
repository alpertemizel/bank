package com.demir.testhub.limits;

import com.demir.testhub.common.TooManyRequestsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Eşzamanlılık (concurrency) sınırı: aynı anda kaç çalıştırma olabileceğini sayar.
 *
 * Neden gerekli? Her çalıştırma bir HTTP isteği thread'ini ve test edilen servise giden bağlantıları,
 * süre boyunca (bir takımda dakikalarca) meşgul eder. Sınır olmasa 50 kişi aynı anda büyük takımlar
 * başlattığında hem TestHub hem de test edilen DEV/UAT servisi yük altında kalır.
 *
 * Kullanım ("try-with-resources"): try (var permit = runLimiter.acquire(projectId)) { ...çalıştır... }
 * Permit AutoCloseable olduğu için try bloğu bitince, hata fırlasa bile, close() kendiliğinden çağrılır
 * ve yer boşalır. Elle release() unutma riski yok.
 *
 * Sınır doluysa BEKLEMEYİZ, hemen 429 döneriz: kuyrukta bekleyen istekler de thread tutar ve kullanıcı
 * ekranda nedenini bilmeden dönen bir çark görür. "Şu an dolu, biraz sonra tekrar dene" daha açık.
 *
 * synchronized: aynı anda yalnızca bir thread bu metotlara girebilir. Sayaçları iki thread aynı anda
 * okuyup artırırsa ikisi de "yer var" sanabilirdi (race condition); kilit bunu önler. İşlem sadece
 * birkaç sayı karşılaştırması olduğu için kilit hiç beklenecek kadar uzun tutulmaz.
 */
@Component
public class RunLimiter {

    private static final Logger log = LoggerFactory.getLogger(RunLimiter.class);

    private final LimitProperties properties;
    private int running;
    private final Map<Long, Integer> runningPerProject = new HashMap<>();

    public RunLimiter(LimitProperties properties) {
        this.properties = properties;
    }

    /** Yer varsa bir izin (permit) verir; yoksa 429 (TooManyRequestsException). */
    public synchronized Permit acquire(Long projectId) {
        int inProject = runningPerProject.getOrDefault(projectId, 0);
        if (inProject >= properties.maxConcurrentRunsPerProject()) {
            log.warn("Çalıştırma reddedildi: proje={} sınırı dolu ({})", projectId, inProject);
            throw new TooManyRequestsException("Bu projede aynı anda en fazla "
                    + properties.maxConcurrentRunsPerProject()
                    + " çalıştırma olabilir. Süren çalıştırmalar bitince tekrar deneyin.");
        }
        if (running >= properties.maxConcurrentRuns()) {
            log.warn("Çalıştırma reddedildi: platform sınırı dolu ({})", running);
            throw new TooManyRequestsException("TestHub şu anda çok yoğun (aynı anda en fazla "
                    + properties.maxConcurrentRuns() + " çalıştırma). Biraz sonra tekrar deneyin.");
        }
        running++;
        runningPerProject.put(projectId, inProject + 1);
        return new Permit(projectId);
    }

    private synchronized void release(Long projectId) {
        running--;
        // merge: değer 1 ise null'a (yani kaydın silinmesine) çevirir; boş projeler haritada birikmez.
        runningPerProject.merge(projectId, -1, (current, delta) -> current + delta == 0 ? null : current + delta);
    }

    /** Senaryo/takım için süre sınırını şimdiden başlatır. */
    public RunDeadline startDeadline() {
        return new RunDeadline(Instant.now().plus(properties.maxRunDuration()), properties.maxRunDuration());
    }

    /** Alınan bir yer. close() ile (try-with-resources'ta kendiliğinden) bırakılır; ikinci close() bir şey yapmaz. */
    public final class Permit implements AutoCloseable {

        private final Long projectId;
        private boolean closed;

        private Permit(Long projectId) {
            this.projectId = projectId;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                release(projectId);
            }
        }
    }

    /**
     * Çok adımlı bir çalıştırmanın bitiş zamanı. Her adımdan ÖNCE isOver() sorulur; çalışmakta olan
     * adım yarıda kesilmez (onun sınırı testhub.outbound.response-timeout). Bu yüzden gerçek süre en fazla
     * "sınır + bir isteğin zaman aşımı" kadar olabilir.
     */
    public record RunDeadline(Instant deadline, Duration limit) {

        public boolean isOver() {
            return Instant.now().isAfter(deadline);
        }

        /** Ör. "Süre sınırı (10 dk) aşıldı; kalan 3 test çalıştırılmadı." */
        public String stopReason(int remaining, String unit) {
            return "Süre sınırı (" + describe(limit) + ") aşıldı; kalan " + remaining + " " + unit
                    + " çalıştırılmadı.";
        }

        static String describe(Duration duration) {
            if (duration.toSeconds() >= 60 && duration.toSecondsPart() == 0) {
                return duration.toMinutes() + " dk";
            }
            if (duration.toSeconds() >= 1 && duration.toMillisPart() == 0) {
                return duration.toSeconds() + " sn";
            }
            return duration.toMillis() + " ms";
        }
    }
}
