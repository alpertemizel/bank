package com.demir.testhub.limits;

import com.demir.testhub.common.TooManyRequestsException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * RunLimiter'ın sayma mantığı. Spring gerekmiyor: nesneyi kendimiz oluşturuyoruz (birim testi, hızlı).
 */
class RunLimiterTests {

    // Platformda en fazla 3, projede en fazla 2 çalıştırma.
    private final RunLimiter limiter = new RunLimiter(new LimitProperties(3, 2, Duration.ofMinutes(1), null, null));

    @Test
    void projectLimitIsEnforcedAndOtherProjectsAreUnaffected() {
        RunLimiter.Permit a1 = limiter.acquire(1L);
        RunLimiter.Permit a2 = limiter.acquire(1L);

        assertThatThrownBy(() -> limiter.acquire(1L))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("Bu API'de aynı anda en fazla 2");
        // Başka bir projenin hakkı ayrı.
        RunLimiter.Permit b1 = limiter.acquire(2L);

        a1.close();
        b1.close();
        a2.close();
    }

    @Test
    void globalLimitIsEnforced() {
        limiter.acquire(1L);
        limiter.acquire(2L);
        limiter.acquire(3L);

        assertThatThrownBy(() -> limiter.acquire(4L))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("çok yoğun");
    }

    @Test
    void closingReleasesTheSlotAndSecondCloseDoesNothing() {
        RunLimiter.Permit first = limiter.acquire(1L);
        RunLimiter.Permit second = limiter.acquire(1L);
        first.close();
        // İkinci close() sayacı bir daha azaltmamalı; azaltsaydı sınır sessizce 3'e çıkardı.
        first.close();

        RunLimiter.Permit third = limiter.acquire(1L);
        assertThatThrownBy(() -> limiter.acquire(1L)).isInstanceOf(TooManyRequestsException.class);

        second.close();
        third.close();
    }

    @Test
    void tryWithResourcesReleasesEvenWhenTheRunThrows() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> {
                try (RunLimiter.Permit permit = limiter.acquire(1L)) {
                    throw new IllegalStateException("çalıştırma patladı");
                }
            }).isInstanceOf(IllegalStateException.class);
        }
        // Yer sızdırılsaydı 3. turda 429 alırdık.
        limiter.acquire(1L).close();
    }

    @Test
    void stopReasonDescribesTheLimit() {
        assertThat(new RunLimiter.RunDeadline(null, Duration.ofMinutes(10)).stopReason(3, "test"))
                .isEqualTo("Süre sınırı (10 dk) aşıldı; kalan 3 test çalıştırılmadı.");
        assertThat(RunLimiter.RunDeadline.describe(Duration.ofSeconds(90))).isEqualTo("90 sn");
        assertThat(RunLimiter.RunDeadline.describe(Duration.ofMillis(1))).isEqualTo("1 ms");
    }

    // --- İptal (Faz 6a): iptal işareti süre sınırına bağlı; süre sınırına bakan her yer iptali de görür ---

    @Test
    void cancellationEndsTheDeadlineAndChangesTheMessage() {
        Cancellation cancellation = new Cancellation();
        RunLimiter.RunDeadline deadline = limiter.startDeadline(cancellation);
        assertThat(deadline.isOver()).isFalse();
        assertThat(deadline.fits(Duration.ofSeconds(1))).isTrue();

        assertThat(cancellation.cancel(Cancellation.Cause.USER)).isTrue();
        // İkinci istek ilkini değiştirmez (denetim kaydı bir kez yazılsın diye false döner).
        assertThat(cancellation.cancel(Cancellation.Cause.SHUTDOWN)).isFalse();

        // Henüz hiçbir şey atlanmadı: "iptal edildi" sayılması için motorun iptali görmesi gerekir.
        assertThat(cancellation.wasHonored()).isFalse();
        assertThat(deadline.isOver()).isTrue();
        assertThat(cancellation.wasHonored()).isTrue();
        assertThat(deadline.fits(Duration.ofMillis(1))).isFalse();
        assertThat(deadline.remaining()).isEqualTo(Duration.ZERO);
        assertThat(deadline.stopReason(2, "adım")).isEqualTo("Çalıştırma iptal edildi; kalan 2 adım çalıştırılmadı.");
        assertThat(deadline.waitStopReason(Duration.ofSeconds(5))).isEqualTo("Çalıştırma iptal edildi.");
    }

    @Test
    void cancellingWakesUpASleepingRun() throws InterruptedException {
        Cancellation cancellation = new Cancellation();
        RunLimiter.RunDeadline deadline = limiter.startDeadline(cancellation);
        // Başka bir thread 100 ms sonra iptal eder; 30 sn'lik bekleme hemen bitmeli.
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            cancellation.cancel(Cancellation.Cause.USER);
        });

        long start = System.nanoTime();
        boolean completed = deadline.sleep(Duration.ofSeconds(30));
        Duration slept = Duration.ofNanos(System.nanoTime() - start);

        assertThat(completed).isFalse();
        assertThat(slept).isLessThan(Duration.ofSeconds(5));
        assertThat(cancellation.wasHonored()).isTrue();
        // İptal yoksa bekleme tamamlanır.
        assertThat(limiter.startDeadline().sleep(Duration.ofMillis(10))).isTrue();
    }

    @Test
    void cleanupAfterCancellationGetsItsGraceFromTheCancelMoment() {
        Cancellation cancellation = new Cancellation();
        RunLimiter.RunDeadline main = limiter.startDeadline(cancellation);
        cancellation.cancel(Cancellation.Cause.USER);

        RunLimiter.RunDeadline cleanup = limiter.cleanupDeadline(main);

        // Ek süre (30 sn) iptal anından başlar; senaryonun 1 dakikalık sınırının sonundan değil.
        assertThat(cleanup.deadline()).isEqualTo(cancellation.requestedAt().plusSeconds(30));
        // Temizlik iptal edilemez: kendi (boş) işareti var.
        assertThat(cleanup.isOver()).isFalse();
        assertThat(cleanup.isCancelled()).isFalse();
    }
}
