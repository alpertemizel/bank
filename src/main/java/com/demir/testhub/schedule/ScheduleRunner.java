package com.demir.testhub.schedule;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.common.TooManyRequestsException;
import com.demir.testhub.history.RunTrigger;
import com.demir.testhub.suite.SuiteRunResponse;
import com.demir.testhub.suite.SuiteRunService;
import com.demir.testhub.testrun.TestRunRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/**
 * Zamanı gelmiş zamanlamaları çalıştırır. Zamanlama (ne zaman çağrılacağı) ScheduleTicker'da;
 * böylece testler 30 saniye beklemeden runDue'yu doğrudan çağırabilir.
 *
 * Zamanlamalar SIRAYLA çalışır: aynı anda çok sayıda takımın hedef servislere yüklenmesini istemiyoruz.
 * Takımlar elle çalıştırmayla aynı yoldan geçer (SuiteRunService): aynı sınırlar (RunLimiter), aynı maskeleme,
 * aynı geçmiş kaydı. Tek fark, geçmişte ve denetim kaydında "zamanlanmış" görünmesi.
 *
 * @Transactional değil: her zamanlamanın alınması ve sonucunun yazılması kendi kısa transaction'ında olur.
 */
@Component
public class ScheduleRunner {

    private static final Logger log = LoggerFactory.getLogger(ScheduleRunner.class);

    private final ScheduleService scheduleService;
    private final SuiteRunService suiteRunService;
    private final ScheduleProperties properties;

    public ScheduleRunner(ScheduleService scheduleService, SuiteRunService suiteRunService,
                          ScheduleProperties properties) {
        this.scheduleService = scheduleService;
        this.suiteRunService = suiteRunService;
        this.properties = properties;
    }

    /**
     * "now" anına kadar zamanı gelmiş zamanlamaları çalıştırır.
     *
     * "now" turun başında bir kez belirlenir: tur sırasında (takımlar dakikalar sürebilir) yeniden vakti gelen
     * bir zamanlama bu turda tekrar alınmaz, bir sonraki tura kalır. Böylece tek bir sık zamanlama
     * diğerlerinin sırasını sonsuza dek kapatamaz.
     *
     * @return çalıştırılan zamanlama sayısı
     */
    public int runDue(Instant now) {
        int count = 0;
        while (count < properties.maxRunsPerTick()) {
            Optional<ScheduleService.Claim> claim = scheduleService.claimNextDue(now);
            if (claim.isEmpty()) {
                break;
            }
            execute(claim.get());
            count++;
        }
        return count;
    }

    private void execute(ScheduleService.Claim claim) {
        Instant startedAt = Instant.now();
        try {
            SuiteRunResponse result = suiteRunService.run(claim.projectId(), claim.suiteId(),
                    new TestRunRequest(claim.environmentId(), claim.variables()), RunTrigger.SCHEDULE);
            ScheduleStatus status = result.passed() ? ScheduleStatus.PASSED : ScheduleStatus.FAILED;
            scheduleService.recordOutcome(claim.scheduleId(), startedAt, result.runId(), status, result.stopReason());
            log.info("Zamanlama çalıştı: '{}' -> {} (çalıştırma #{})", claim.name(), status, result.runId());
        } catch (RuntimeException e) {
            // Takım hiç çalışamadı. Hata kimseye ekranda gösterilmez; zamanlamanın son durumu olarak saklanır
            // ve log'a yazılır. Bir sonraki çalışma zamanı zaten ilerletildi; zamanlayıcı durmaz.
            String message = messageOf(e);
            scheduleService.recordOutcome(claim.scheduleId(), startedAt, null, ScheduleStatus.ERROR, message);
            if (isExpected(e)) {
                log.warn("Zamanlama çalışamadı: '{}': {}", claim.name(), message);
            } else {
                log.error("Zamanlama çalışırken beklenmeyen hata: '{}'", claim.name(), e);
            }
        }
    }

    // Bizim fırlattığımız hatalar (404/400/409/429) kullanıcıya gösterilmek için yazılmış Türkçe mesajlar taşır.
    private static boolean isExpected(RuntimeException e) {
        return e instanceof NotFoundException || e instanceof BadRequestException
                || e instanceof ConflictException || e instanceof TooManyRequestsException;
    }

    // Beklenmeyen hatanın mesajı iç ayrıntı (SQL, adres...) içerebilir; ekrana yalnızca türünü yazıyoruz.
    private static String messageOf(RuntimeException e) {
        return isExpected(e) ? e.getMessage() : "Beklenmeyen hata (" + e.getClass().getSimpleName() + "); ayrıntı sunucu logunda";
    }
}
