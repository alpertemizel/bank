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
}
