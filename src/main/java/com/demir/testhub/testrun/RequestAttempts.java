package com.demir.testhub.testrun;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.UpstreamException;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.execution.Execution;
import com.demir.testhub.execution.RequestExecutor;
import com.demir.testhub.execution.RequestSpec;
import com.demir.testhub.limits.RunLimiter;
import com.demir.testhub.outbound.OutboundProperties;
import com.demir.testhub.outbound.OutboundResponse;
import com.demir.testhub.outbound.RetryPolicy;
import com.demir.testhub.testrun.TestRunResponse.Attempt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Bir testin isteğini gönderir; testte açıksa geçici hatalarda yeniden dener (Faz 4a). Neyin, hangi metodlarda
 * tekrar denendiği: RetryPolicy.
 *
 * Her deneme AYNI isteği gönderir: değişkenler ({{fn.uuid()}} dahil) bir kez, ilk denemeden önce doldurulur.
 * Böylece sunucu, isteklerin aynı olduğunu (ör. aynı istek kimliği) görebilir.
 *
 * Beklemeler çalıştırmanın süre sınırına (RunDeadline) sayılır: bekleme sınıra sığmıyorsa hiç beklenmez, son
 * denemenin sonucu kullanılır.
 */
@Component
class RequestAttempts {

    private static final Logger log = LoggerFactory.getLogger(RequestAttempts.class);

    private static final String AMBIGUOUS_HINT = " İşlem yapılmış da olabilir, yapılmamış da; istek tekrar gönderilmedi."
            + " Kaydın oluşup oluşmadığını ayrıca kontrol edin.";

    private final RequestExecutor requestExecutor;
    private final OutboundProperties properties;

    RequestAttempts(RequestExecutor requestExecutor, OutboundProperties properties) {
        this.requestExecutor = requestExecutor;
        this.properties = properties;
    }

    /**
     * Gönderimin sonucu.
     *
     * @param execution son denemenin isteği ve yanıtı; hiç yanıt alınamadıysa null
     * @param error     yanıt alınamadıysa nedeni (kullanıcıya gösterilir)
     * @param ambiguous istek hedefe ulaşmış olabilir ama yanıt gelmedi ve metod veriyi değiştiren türden (POST...):
     *                  işlemin yapılıp yapılmadığı bilinmiyor
     * @param attempts  denemelerin listesi; tek deneme yapıldıysa ve söylenecek bir not yoksa null
     */
    record Sent(Execution execution, String error, boolean ambiguous, List<Attempt> attempts) {
    }

    /**
     * @param retries  testin tekrar deneme sayısı (0: tek gönderim). Güvenli olmayan metodda her zaman 0 sayılır.
     * @param deadline çalıştırmanın süre sınırı; beklemeler buna sığmalı
     */
    Sent send(Environment environment, RequestSpec spec, Collection<String> secrets, int retries,
              RunLimiter.RunDeadline deadline) {
        boolean safe = RetryPolicy.isSafe(spec.method());
        // Kayıtta zaten engelli (RetryPolicy.checkRetryAttempts); yine de veriyi değiştiren istek asla tekrarlanmaz.
        int allowedRetries = safe ? retries : 0;
        List<Attempt> attempts = new ArrayList<>();
        Long waitedMs = null;
        Execution execution;
        UpstreamException failure;
        String note = null;

        for (int number = 1; ; number++) {
            Instant start = Instant.now();
            execution = null;
            failure = null;
            try {
                execution = requestExecutor.execute(environment, spec, secrets);
            } catch (BadRequestException e) {
                // Kural ihlali (izinsiz adres, geçersiz başlık): tekrar denemek sonucu değiştirmez.
                return new Sent(null, e.getMessage(), false, listOrNull(attempts, null));
            } catch (UpstreamException e) {
                failure = e;
            }
            OutboundResponse response = execution == null ? null : execution.response();
            attempts.add(new Attempt(number,
                    response == null ? null : response.status(),
                    response == null ? Duration.between(start, Instant.now()).toMillis() : response.durationMs(),
                    failure == null ? null : failure.getMessage(),
                    waitedMs, null));

            boolean retryable = failure != null || RetryPolicy.isRetryableStatus(response.status());
            if (!retryable || number > allowedRetries) {
                break;
            }

            Duration wait = RetryPolicy.backoff(properties.retryBaseDelay(), number);
            Duration retryAfter = response == null ? null
                    : RetryPolicy.retryAfter(response.firstHeader(HttpHeaders.RETRY_AFTER), Instant.now());
            if (retryAfter != null) {
                // Sunucu ne zaman geleceğimizi söylediyse ona uyarız; çok uzunsa beklemeyiz.
                if (retryAfter.compareTo(properties.maxRetryAfter()) > 0) {
                    note = "Sunucu " + describe(retryAfter) + " sonra tekrar denenmesini istedi (Retry-After); en fazla "
                            + describe(properties.maxRetryAfter()) + " beklenir, tekrar denenmedi.";
                    break;
                }
                wait = retryAfter;
            }
            if (!deadline.fits(wait)) {
                note = deadline.isCancelled() ? deadline.cancellation().reason() + "; tekrar denenmedi."
                        : "Süre sınırı " + describe(wait) + " beklemeye yetmiyor; tekrar denenmedi.";
                break;
            }
            log.info("Tekrar denenecek: {} {} -> {}; {} ms sonra ({}/{}. tekrar)", spec.method(), spec.path(),
                    response == null ? failure.getMessage() : response.status(), wait.toMillis(), number,
                    allowedRetries);
            try {
                // İptal edilebilir bekleme (Faz 6a): "İptal"e basılınca hemen uyanır.
                if (!deadline.sleep(wait)) {
                    note = deadline.cancellation().reason() + "; beklerken durduruldu, tekrar denenmedi.";
                    break;
                }
            } catch (InterruptedException e) {
                // Uygulama kapanıyor: beklemeyi bırak, "kesildi" bilgisini üst katmanlar da görsün.
                Thread.currentThread().interrupt();
                note = "Tekrar deneme yarıda kesildi (uygulama kapanıyor olabilir).";
                break;
            }
            waitedMs = wait.toMillis();
        }

        List<Attempt> shown = listOrNull(attempts, note);
        if (execution != null) {
            return new Sent(execution, null, false, shown);
        }
        String error = failure.getMessage() + (attempts.size() > 1 ? " (" + attempts.size() + " deneme)" : "");
        if (failure.mayHaveBeenDelivered() && !safe) {
            return new Sent(null, "Sonuç belirsiz: istek gönderildi ama yanıt alınamadı. " + error + "." + AMBIGUOUS_HINT,
                    true, shown);
        }
        return new Sent(null, error, false, shown);
    }

    // Tek deneme ve not yoksa liste göstermeye değmez (sonuçta zaten yanıt/hata var).
    private static List<Attempt> listOrNull(List<Attempt> attempts, String note) {
        if (attempts.isEmpty() || (attempts.size() == 1 && note == null)) {
            return null;
        }
        if (note != null) {
            Attempt last = attempts.removeLast();
            attempts.add(last.withNote(note));
        }
        return List.copyOf(attempts);
    }

    private static String describe(Duration duration) {
        return duration.toMillis() % 1000 == 0 ? duration.toSeconds() + " sn" : duration.toMillis() + " ms";
    }
}
