package com.demir.testhub.history;

import com.demir.testhub.limits.Cancellation;
import com.demir.testhub.limits.RunLimiter;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Bir çalıştırmanın yaşam döngüsünü yürütür (Faz 6a): kaydı "RUNNING" olarak yaz → motoru çalıştır → sonucu ve son
 * durumu yaz → yeri (RunLimiter izni) bırak. Test, senaryo ve takım servisleri motoru bununla çalıştırır; böylece
 * üçü de aynı kuralla kaydedilir, izlenir ve iptal edilir.
 *
 * İki yol var:
 * - runAndWait: motor ÇAĞIRANIN thread'inde çalışır, sonuç dönünce biter. Eski "POST .../run" uçları ve zamanlayıcı
 *   böyle çalışır; yanıtları değişmedi.
 * - runInBackground: motor ayrı bir thread'de çalışır, çağıran hemen çalıştırma numarasını alır
 *   ("POST .../run?async=true" → 202). Ekran GET /api/runs/{id} ile ilerlemeyi izler.
 *
 * Doğrulama hataları (404, 400) ve sınır (429) iki yolda da çalıştırma BAŞLAMADAN, isteği alan thread'de olur:
 * servisler bunları buraya gelmeden denetler. Arka planda başlatılan bir çalıştırmanın hatası artık yalnızca
 * sonucunda görünür.
 *
 * Sanal thread (virtual thread, Java 21+): işletim sistemi thread'i değil, JVM'in yönettiği çok hafif bir thread.
 * Çalıştırmalar zamanlarının çoğunu ağ yanıtı bekleyerek geçirir; sanal thread beklerken işletim sistemi thread'ini
 * bırakır. Sayılarını RunLimiter zaten sınırladığı için ayrıca bir havuz boyutu gerekmez.
 */
@Component
public class RunLauncher {

    private static final Logger log = LoggerFactory.getLogger(RunLauncher.class);

    /** Kapanışta süren çalıştırmaların durmasını en fazla bu kadar bekleriz. */
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(20);

    private final RunHistoryService runHistoryService;
    private final ActiveRuns activeRuns;
    // Her işe yeni bir sanal thread; adları loglarda "testhub-run-1", "testhub-run-2"...
    private final ExecutorService executor =
            Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("testhub-run-", 1).factory());

    public RunLauncher(RunHistoryService runHistoryService, ActiveRuns activeRuns) {
        this.runHistoryService = runHistoryService;
        this.activeRuns = activeRuns;
    }

    /**
     * Motorun kendisi: servis bunu verir, RunLauncher uygun thread'de çağırır.
     *
     * @param <R> ekrana dönen yanıtın türü (TestRunResponse, ScenarioRunResponse, SuiteRunResponse)
     */
    @FunctionalInterface
    public interface Body<R> {
        /**
         * @param run iptal işareti (RunLimiter.startDeadline'a verilir) ve ilerleme (her biten işte advance)
         */
        Finished<R> run(ActiveRun run);
    }

    /**
     * Motorun sonucu.
     *
     * @param response çağırana dönen yanıt (beklenen çalıştırmada HTTP yanıtı)
     * @param outcome  geçmişe yazılacak sonuç
     */
    public record Finished<R>(R response, RunOutcome outcome) {
    }

    /**
     * Çalıştırmayı bu thread'de yürütür ve sonucunu döner. Bu sırada da geçmişte "RUNNING" görünür, iptal edilebilir.
     *
     * @param permit RunLimiter'dan alınmış yer; çalıştırma bitince (hata olsa bile) bırakılır
     * @param unit   ilerlemedeki işin adı: "test", "adım" ya da "iterasyon"
     */
    public <R> R runAndWait(NewRun run, RunLimiter.Permit permit, String unit, Body<R> body) {
        ActiveRun active = begin(run, permit, unit);
        return execute(run, active, permit, body);
    }

    /**
     * Çalıştırmayı arka planda başlatır ve hemen döner. Kayıt dönmeden ÖNCE yazılır: dönen numarayla
     * GET /api/runs/{id} hemen "RUNNING" bulur.
     */
    public <R> RunStartedResponse runInBackground(NewRun run, RunLimiter.Permit permit, String unit, Body<R> body) {
        ActiveRun active = begin(run, permit, unit);
        // Kullanıcı bilgisi thread'e bağlıdır; yeni thread'de boş olurdu ve denetim kaydına "anonim" yazılırdı.
        // DelegatingSecurityContextRunnable, isteği atanı işle birlikte yeni thread'e taşır.
        try {
            executor.execute(new DelegatingSecurityContextRunnable(() -> {
                try {
                    execute(run, active, permit, body);
                } catch (RuntimeException e) {
                    // Kayıt zaten INTERRUPTED yapıldı (execute); burada yalnızca hatanın kendisi loglanır.
                    log.error("Arka plandaki çalıştırma #{} beklenmeyen bir hatayla bitti", run.id(), e);
                }
            }));
        } catch (RejectedExecutionException e) {
            // Yalnızca uygulama kapanırken olur: yeni iş kabul edilmez.
            activeRuns.remove(run.id());
            permit.close();
            runHistoryService.interrupt(run, 0);
            throw e;
        }
        log.info("Çalıştırma #{} arka planda başladı: {} '{}'", run.id(), run.kind(), run.targetName());
        return new RunStartedResponse(run.id(), RunStatus.RUNNING);
    }

    // Önce listeye, sonra veritabanına: kayıt "RUNNING" görünür görünmez iptal de edilebilsin.
    private ActiveRun begin(NewRun run, RunLimiter.Permit permit, String unit) {
        ActiveRun active = activeRuns.register(run.id(), new RunProgress(run.totalCount(), unit));
        try {
            runHistoryService.begin(run);
        } catch (RuntimeException e) {
            activeRuns.remove(run.id());
            permit.close();
            throw e;
        }
        return active;
    }

    /**
     * Motoru çalıştırır, sonucu yazar. Ne olursa olsun yer bırakılır ve çalıştırma listeden çıkar.
     *
     * try (permit): "try-with-resources"un var olan bir değişkenle kullanımı; blok bitince permit.close() çağrılır.
     */
    private <R> R execute(NewRun run, ActiveRun active, RunLimiter.Permit permit, Body<R> body) {
        try (permit) {
            Finished<R> finished = body.run(active);
            RunStatus status = statusOf(active.cancellation());
            runHistoryService.finish(run, status, finished.outcome());
            return finished.response();
        } catch (RuntimeException | Error e) {
            // Motorda beklenmeyen bir hata (bug) ya da sonuç yazılamadı: kayıt "sürüyor" görünmesin.
            markInterrupted(run);
            throw e;
        } finally {
            activeRuns.remove(run.id());
        }
    }

    /**
     * İptal istendi VE motor bu yüzden bir şeyi çalıştırmadıysa iptal edilmiş sayılır. İptal son adımdan sonra
     * geldiyse çalıştırma aslında tamamlanmıştır.
     */
    private static RunStatus statusOf(Cancellation cancellation) {
        if (!cancellation.wasHonored()) {
            return RunStatus.COMPLETED;
        }
        return cancellation.cause() == Cancellation.Cause.SHUTDOWN ? RunStatus.INTERRUPTED : RunStatus.CANCELLED;
    }

    private void markInterrupted(NewRun run) {
        try {
            runHistoryService.interrupt(run, Duration.between(run.startedAt(), Instant.now()).toMillis());
        } catch (RuntimeException e) {
            // Veritabanına hiç ulaşılamıyorsa kayıt RUNNING kalır; bir sonraki açılışta INTERRUPTED olur.
            log.error("Çalıştırma #{} yarıda kaldı ama kaydı güncellenemedi", run.id(), e);
        }
    }

    /**
     * Açılışta: önceki çalışmadan "RUNNING" kalan kayıtlar (uygulama çalıştırma sürerken kapandı ya da çöktü)
     * INTERRUPTED yapılır. ApplicationReadyEvent: uygulama tamamen açılınca bir kez yayınlanır.
     *
     * Tek sunucu varsayımı (bkz. ActiveRuns): aynı veritabanını kullanan başka bir TestHub kopyası o anda çalıştırma
     * yürütüyorsa onun kaydı da işaretlenir; o çalıştırma bitince kendi sonucunu yine yazar.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void interruptLeftovers() {
        int count = runHistoryService.interruptLeftovers();
        if (count > 0) {
            log.warn("Önceki çalışmadan yarıda kalan {} çalıştırma INTERRUPTED olarak işaretlendi", count);
        }
    }

    /**
     * Kapanış: süren çalıştırmalara "dur" denir (bir sonraki adımda dururlar, o ana kadarki sonuç INTERRUPTED olarak
     * yazılır), en fazla SHUTDOWN_WAIT beklenir. Yetişemeyenler RUNNING kalır; bir sonraki açılışta işaretlenir.
     *
     * @PreDestroy: Spring, uygulama kapanırken bean'i yok etmeden önce çağırır. Bu bean RunHistoryService'e
     * (dolayısıyla veritabanına) bağlı olduğu için onlardan ÖNCE kapanır; sonuçlar hâlâ yazılabilir.
     */
    @PreDestroy
    void shutdown() throws InterruptedException {
        int cancelled = activeRuns.cancelAll(Cancellation.Cause.SHUTDOWN);
        executor.shutdown();
        if (cancelled > 0) {
            log.info("Uygulama kapanıyor: süren {} çalıştırmaya dur dendi", cancelled);
        }
        if (!executor.awaitTermination(SHUTDOWN_WAIT.toSeconds(), TimeUnit.SECONDS)) {
            log.warn("{} içinde bitmeyen çalıştırmalar var; açılışta INTERRUPTED olarak işaretlenecekler",
                    SHUTDOWN_WAIT);
        }
    }
}
