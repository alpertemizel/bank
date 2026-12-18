package com.demir.testhub.limits;

import com.demir.testhub.common.TooManyRequestsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Eşzamanlılık (concurrency) sınırı: aynı anda kaç çalıştırma olabileceğini sayar.
 *
 * Neden gerekli? Her çalıştırma bir thread'i (beklenen çalıştırmada HTTP isteğinin thread'ini, arka plandakinde
 * bir sanal thread'i, Faz 6a) ve test edilen servise giden bağlantıları, süre boyunca (bir takımda dakikalarca)
 * meşgul eder. Sınır olmasa 50 kişi aynı anda büyük takımlar başlattığında hem TestHub hem de test edilen
 * DEV/UAT servisi yük altında kalır. Arka planda çalıştırmada izin, isteği alan thread'de alınır (doluysa yine
 * hemen 429) ve çalıştırma bitince arka plandaki thread'de bırakılır.
 *
 * Kullanım ("try-with-resources"): try (var permit = runLimiter.acquire(projectId)) { ...çalıştır... }
 * Permit AutoCloseable olduğu için try bloğu bitince, hata fırlasa bile, close() kendiliğinden çağrılır
 * ve yer boşalır. Elle release() unutma riski yok.
 *
 * Sınır doluysa BEKLEMEYİZ, hemen 429 döneriz: kuyrukta bekleyen istekler de thread tutar ve kullanıcı
 * ekranda nedenini bilmeden dönen bir çark görür. "Şu an dolu, biraz sonra tekrar dene" daha açık.
 *
 * Çok projeli senaryo/takım (V14) dokunduğu HER projede bir yer kaplar: PayHub'ın sınırı doluysa, PayHub'a
 * istek atacak bir senaryo da beklemeden reddedilir. Platform sınırından ise tek yer düşer.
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
    public Permit acquire(Long projectId) {
        return acquire(List.of(projectId));
    }

    /** Çok projeli çalıştırma: her projede ve platformda yer varsa izin verir, yoksa hiçbirinden yer almaz. */
    public synchronized Permit acquire(Collection<Long> projectIds) {
        // Önce hepsine bak, sonra say: bir projede yer yoksa diğerlerinin sayacı da değişmemeli.
        for (Long projectId : projectIds) {
            int inProject = runningPerProject.getOrDefault(projectId, 0);
            if (inProject >= properties.maxConcurrentRunsPerProject()) {
                log.warn("Çalıştırma reddedildi: proje={} sınırı dolu ({})", projectId, inProject);
                throw new TooManyRequestsException("Bu API'de aynı anda en fazla "
                        + properties.maxConcurrentRunsPerProject()
                        + " çalıştırma olabilir. Süren çalıştırmalar bitince tekrar deneyin.");
            }
        }
        if (running >= properties.maxConcurrentRuns()) {
            log.warn("Çalıştırma reddedildi: platform sınırı dolu ({})", running);
            throw new TooManyRequestsException("TestHub şu anda çok yoğun (aynı anda en fazla "
                    + properties.maxConcurrentRuns() + " çalıştırma). Biraz sonra tekrar deneyin.");
        }
        running++;
        List<Long> held = List.copyOf(projectIds);
        held.forEach(projectId -> runningPerProject.merge(projectId, 1, Integer::sum));
        return new Permit(held);
    }

    private synchronized void release(List<Long> projectIds) {
        running--;
        // merge: değer 1 ise null'a (yani kaydın silinmesine) çevirir; boş projeler haritada birikmez.
        projectIds.forEach(projectId -> runningPerProject.merge(projectId, -1,
                (current, delta) -> current + delta == 0 ? null : current + delta));
    }

    /** Süre sınırını şimdiden başlatır; iptal edilemez (yalnızca testlerde ve iptal düğmesi olmayan yerlerde). */
    public RunDeadline startDeadline() {
        return startDeadline(new Cancellation());
    }

    /**
     * Süre sınırını şimdiden başlatır. Çalıştırmanın iptal işareti de sınıra bağlanır: iptal istenince sınır
     * "dolmuş" sayılır, böylece süre sınırına bakan her yer (adımlar, iterasyonlar, beklemeler) iptali de görür.
     */
    public RunDeadline startDeadline(Cancellation cancellation) {
        return new RunDeadline(Instant.now().plus(properties.maxRunDuration()), properties.maxRunDuration(),
                cancellation);
    }

    /**
     * Temizlik adımlarının süre sınırı (Faz 4c): senaryonun sınırından testhub.limits.cleanup-grace (30 sn) sonrası.
     * Süre sınırı dolmuş olsa da temizliğe zaman kalsın (yoksa test verisi ortamda kalır); ama sınırsız değil, takılan
     * bir temizlik çalıştırmayı sonsuza kadar uzatmasın. Veri setli senaryoda her iterasyon aynı bitiş anını kullanır:
     * ek süre çalıştırma başına bir kez verilir, iterasyon başına değil.
     *
     * İptal (Faz 6a): çalıştırma iptal edildiyse temizlik yine çalışır (Java'daki finally gibi); ek süre bu kez iptal
     * anından başlar. Temizliğin kendisi iptal edilemez (yeni, boş bir işaret alır): yarıda kalan temizlik test
     * verisini ortamda bırakırdı. Yine de ek süreyle sınırlı.
     */
    public RunDeadline cleanupDeadline(RunDeadline main) {
        Instant base = main.deadline();
        Instant cancelledAt = main.cancellation().requestedAt();
        if (cancelledAt != null && cancelledAt.isBefore(base)) {
            base = cancelledAt;
        }
        return new RunDeadline(base.plus(properties.cleanupGrace()), main.limit());
    }

    /** Temizliğe verilen ek süre; mesajlarda geçer. */
    public Duration cleanupGrace() {
        return properties.cleanupGrace();
    }

    /** Alınan bir yer. close() ile (try-with-resources'ta kendiliğinden) bırakılır; ikinci close() bir şey yapmaz. */
    public final class Permit implements AutoCloseable {

        private final List<Long> projectIds;
        private boolean closed;

        private Permit(List<Long> projectIds) {
            this.projectIds = projectIds;
        }

        // synchronized: arka planda çalıştırmada izni alan thread ile bırakan thread farklıdır (bkz. sınıf açıklaması).
        @Override
        public synchronized void close() {
            if (!closed) {
                closed = true;
                release(projectIds);
            }
        }
    }

    /**
     * Çok adımlı bir çalıştırmanın bitiş zamanı. Her adımdan ÖNCE isOver() sorulur; çalışmakta olan
     * adım yarıda kesilmez (onun sınırı testhub.outbound.response-timeout). Bu yüzden gerçek süre en fazla
     * "sınır + bir isteğin zaman aşımı" kadar olabilir.
     *
     * İptal (Faz 6a) de buradan geçer: iptal istenince isOver() true, fits() false döner ve sleep() hemen uyanır.
     * Mesajlar da nedeni söyler: "Çalıştırma iptal edildi; kalan 3 adım çalıştırılmadı."
     *
     * @param cancellation çalıştırmanın iptal işareti. Record'un kendisi değişmez ama bu nesne değişebilir:
     *                     iptal isteği başka bir thread'den gelir (bkz. Cancellation).
     */
    public record RunDeadline(Instant deadline, Duration limit, Cancellation cancellation) {

        /** İptal edilemeyen sınır. */
        public RunDeadline(Instant deadline, Duration limit) {
            this(deadline, limit, new Cancellation());
        }

        /** Süre doldu mu ya da iptal mi istendi? true ise sıradaki adım/iterasyon/test çalıştırılmaz. */
        public boolean isOver() {
            if (cancellation.isRequested()) {
                cancellation.honor();
                return true;
            }
            return Instant.now().isAfter(deadline);
        }

        /** İptal istendi mi? Yalnızca mesajı seçmek için; kararı isOver()/fits() verir. */
        public boolean isCancelled() {
            return cancellation.isRequested();
        }

        /** Sınıra kalan süre; geçtiyse ya da iptal istendiyse sıfır. */
        public Duration remaining() {
            if (cancellation.isRequested()) {
                return Duration.ZERO;
            }
            Duration left = Duration.between(Instant.now(), deadline);
            return left.isNegative() ? Duration.ZERO : left;
        }

        /**
         * wait kadar beklemeye zaman var mı? İptal istendiyse hayır. Sınıra sığmayan bekleme hiç yapılmaz (sınıra kadar
         * beklemek sonucu değiştirmez, yalnızca thread'i boşa tutar).
         */
        public boolean fits(Duration wait) {
            if (cancellation.isRequested()) {
                cancellation.honor();
                return false;
            }
            return wait.compareTo(remaining()) <= 0;
        }

        /**
         * wait kadar bekler; iptal istenirse hemen uyanır (Thread.sleep'in iptal edilebilir hali).
         *
         * @return true: tamamı beklendi; false: iptal yüzünden yarıda kaldı
         */
        public boolean sleep(Duration wait) throws InterruptedException {
            return cancellation.sleep(wait);
        }

        /**
         * Bekleme adımı sınırı aşacaksa hiç beklenmez (sınıra kadar beklemek sonuç değiştirmez, yalnızca iş parçacığını
         * boşa tutar). Ör. "Süre sınırı (10 dk) 30 sn beklemeye yetmiyor; kalan 3 adım çalıştırılmadı."
         */
        public String waitStopReason(Duration wait, int remaining, String unit) {
            if (cancellation.isRequested()) {
                return stopReason(remaining, unit);
            }
            return "Süre sınırı (" + describe(limit) + ") " + describe(wait) + " beklemeye yetmiyor; kalan "
                    + remaining + " " + unit + " çalıştırılmadı.";
        }

        /** Kalan iş yokken: "Süre sınırı (10 dk) 2 sn beklemeye yetmiyor." */
        public String waitStopReason(Duration wait) {
            if (cancellation.isRequested()) {
                return cancellation.reason() + ".";
            }
            return "Süre sınırı (" + describe(limit) + ") " + describe(wait) + " beklemeye yetmiyor.";
        }

        /** Ör. "Süre sınırı (10 dk) aşıldı; kalan 3 test çalıştırılmadı." ya da "Çalıştırma iptal edildi; kalan ..." */
        public String stopReason(int remaining, String unit) {
            String why = cancellation.isRequested() ? cancellation.reason()
                    : "Süre sınırı (" + describe(limit) + ") aşıldı";
            return remaining > 0 ? why + "; kalan " + remaining + " " + unit + " çalıştırılmadı." : why + ".";
        }

        /** Süreyi okunur yazar: "10 dk", "30 sn", "500 ms". */
        public static String describe(Duration duration) {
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
