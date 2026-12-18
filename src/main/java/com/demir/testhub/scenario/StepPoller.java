package com.demir.testhub.scenario;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.limits.RunLimiter;
import com.demir.testhub.scenario.ScenarioRunResponse.PollAttempt;
import com.demir.testhub.scenario.ScenarioRunResponse.PollSummary;
import com.demir.testhub.scenario.ScenarioRunResponse.StepStatus;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testrun.TestRunResponse;
import com.demir.testhub.testrun.TestRunner;
import com.demir.testhub.variable.VariableContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * "Sorgula" (Poll Until) adımını çalıştırır (Faz 4b): testi, bitme koşulu doğru çıkana kadar aralıklarla tekrar
 * çalıştırır. Asenkron işlemler için: ödeme isteği "alındı" der, gerçek sonuç birkaç saniye sonra
 * GET /payments/{id} yanıtındaki status alanında görünür.
 *
 * Akış:
 *   1. Testi çalıştır. Çıktıları ({{steps.anahtar.status}}, {{steps.anahtar.httpStatus}}) bağlama yazılır.
 *   2. Bitme koşulunu hesapla. Doğruysa biter: adımın sonucu bu SON yanıtın doğrulamaları (geçti/kaldı).
 *   3. Değilse aralık kadar bekle, 1'e dön. En uzun süre dolarsa adım son yanıtla KALIR.
 *
 * Kurallar:
 * - Koşul hesaplanamazsa (ör. kaynak henüz oluşmadığı için yanıt 404 ve {{steps.x.status}} tanımsız) "henüz değil"
 *   sayılır: kaynak oluşana kadar 404 dönen servisler sık görülür. Süre dolunca son hata mesajda görünür.
 * - İstek hiç gönderilemezse (bağlantı kurulamadı, zaman aşımı) adım hemen kalır: sorgulamak bir şeyin
 *   olmasını beklemektir, ağ hatası beklenen bir şey değil. Geçici hatalar için testin kendi "tekrar deneme"
 *   ayarı (Faz 4a) her sorguda ayrıca çalışır.
 * - Ara sorguların doğrulamaları sonucu etkilemez (status PENDING iken "status == COMPLETED" doğrulaması doğal
 *   olarak kalır). Yalnızca koşul sağlandıktan sonraki yanıtın doğrulamaları sayılır.
 * - Regresyon kontrolü yapılmaz: ara yanıtlar referanstan farklıdır; ilk ara yanıt referans diye kaydedilirdi.
 * - Sorgular arası bekleme senaryonun süre sınırına (RunDeadline) sığmalı; sığmıyorsa sorgulama durur.
 */
@Component
class StepPoller {

    private static final Logger log = LoggerFactory.getLogger(StepPoller.class);

    /** Saklanan en fazla sorgu satırı (en sondakiler). */
    static final int MAX_SHOWN_POLLS = 20;

    private final TestRunner testRunner;

    StepPoller(TestRunner testRunner) {
        this.testRunner = testRunner;
    }

    /**
     * Sorgulamanın sonucu.
     *
     * @param result     son sorgunun test sonucu
     * @param stopReason senaryonun süre sınırı yüzünden durduysa nedeni (sonraki adımlar da çalışmaz); yoksa null
     */
    record Polled(StepStatus status, String message, long durationMs, PollSummary summary, TestRunResponse result,
                  String stopReason) {
    }

    /**
     * @param remainingSteps bu adımdan sonra kalan adım sayısı; süre sınırı mesajında geçer
     */
    Polled poll(ScenarioStep step, TestCaseResponse testCase, Environment environment, VariableContext context,
                RunLimiter.RunDeadline deadline, int remainingSteps) {
        Instant startedAt = Instant.now();
        Duration interval = Duration.ofMillis(step.pollIntervalMs());
        Duration timeout = Duration.ofMillis(step.pollTimeoutMs());
        Instant giveUpAt = startedAt.plus(timeout);
        // ArrayDeque: iki ucundan da hızlı ekleme/çıkarma yapılan liste. Sona ekleyip baştan atarak son 20'yi tutuyoruz.
        Deque<PollAttempt> attempts = new ArrayDeque<>();
        Run run = new Run(step, startedAt, attempts);

        for (int number = 1; ; number++) {
            Instant attemptStart = Instant.now();
            // regressionCheck=false (bkz. sınıf açıklaması). Adım anahtarı verildiği için çıktılar bağlamda
            // {{steps.anahtar.x}} olarak her sorguda yenisiyle DEĞİŞTİRİLİR: koşul hep son yanıtı görür.
            TestRunResponse response = testRunner.run(testCase, environment, context, false, step.stepKey(), deadline)
                    .response();
            if (response.exchange() == null) {
                add(attempts, new PollAttempt(number, null, millisSince(attemptStart), null, false, response.error()));
                return run.finish(StepStatus.FAILED, "İstek gönderilemediği için sorgulama durdu (" + number
                        + ". sorgu).", false, number, response, null);
            }

            StepEvaluator.Condition check = StepEvaluator.condition(step.untilCondition(), context);
            boolean holds = check.error() == null && check.holds();
            add(attempts, new PollAttempt(number, response.exchange().status(), millisSince(attemptStart),
                    check.values(), holds, check.error()));
            if (holds) {
                String when = "Koşul " + number + ". sorguda sağlandı (" + describe(Duration.between(startedAt,
                        Instant.now())) + ")";
                return response.passed()
                        ? run.finish(StepStatus.PASSED, when + ".", true, number, response, null)
                        : run.finish(StepStatus.FAILED, when + " ama doğrulamalar kaldı.", true, number, response, null);
            }

            if (Instant.now().plus(interval).isAfter(giveUpAt)) {
                String last = check.error() != null
                        ? " Son sorguda koşul hesaplanamadı: " + check.error()
                        : " Son sorguda: " + check.values();
                return run.finish(StepStatus.FAILED, "Koşul " + describe(timeout) + " içinde sağlanmadı (" + number
                        + " sorgu)." + last, false, number, response, null);
            }
            if (!deadline.fits(interval)) {
                String stopReason = remainingSteps > 0
                        ? deadline.waitStopReason(interval, remainingSteps, "adım")
                        : deadline.waitStopReason(interval);
                String why = deadline.isCancelled() ? deadline.cancellation().reason() + "; "
                        : "Senaryonun süre sınırı yeni bir sorguya yetmediği için ";
                return run.finish(StepStatus.FAILED, why + "sorgulama durdu; koşul sağlanmadı (" + number
                        + " sorgu).", false, number, response, stopReason);
            }
            try {
                // İptal edilebilir bekleme (Faz 6a): "İptal"e basılınca hemen uyanır.
                if (!deadline.sleep(interval)) {
                    String stopReason = remainingSteps > 0 ? deadline.stopReason(remainingSteps, "adım")
                            : deadline.waitStopReason(interval);
                    return run.finish(StepStatus.FAILED, deadline.cancellation().reason()
                            + "; sorgulama durdu, koşul sağlanmadı (" + number + " sorgu).", false, number, response,
                            stopReason);
                }
            } catch (InterruptedException e) {
                // "Kesildi" bilgisi Thread'e geri yazılır ki üst katmanlar da uygulamanın kapandığını görsün.
                Thread.currentThread().interrupt();
                return run.finish(StepStatus.FAILED, "Sorgulama yarıda kesildi (uygulama kapanıyor olabilir).",
                        false, number, response, null);
            }
        }
    }

    /** Döngü boyunca değişmeyenler; sonucu kurar ve günlüğe yazar. */
    private record Run(ScenarioStep step, Instant startedAt, Deque<PollAttempt> attempts) {

        Polled finish(StepStatus status, String message, boolean satisfied, int count, TestRunResponse result,
                      String stopReason) {
            long durationMs = millisSince(startedAt);
            log.info("Sorgulama bitti: adım '{}' -> {} ({} sorgu, {} ms)", step.stepKey(),
                    satisfied ? "koşul sağlandı" : "koşul sağlanmadı", count, durationMs);
            return new Polled(status, message, durationMs,
                    new PollSummary(step.untilCondition(), satisfied, count, List.copyOf(attempts)), result,
                    stopReason);
        }
    }

    private static void add(Deque<PollAttempt> attempts, PollAttempt attempt) {
        attempts.addLast(attempt);
        if (attempts.size() > MAX_SHOWN_POLLS) {
            attempts.removeFirst();
        }
    }

    private static long millisSince(Instant start) {
        return Duration.between(start, Instant.now()).toMillis();
    }

    /** Mesajlardaki süre: tam dakikaysa "2 dk", 1 sn ve üstü yuvarlanmış "6 sn", daha kısaysa "800 ms". */
    private static String describe(Duration duration) {
        long ms = duration.toMillis();
        if (ms >= 60_000 && ms % 60_000 == 0) {
            return ms / 60_000 + " dk";
        }
        return ms >= 1000 ? Math.round(ms / 1000.0) + " sn" : ms + " ms";
    }
}
