package com.demir.mockbank.admin;

import com.demir.mockbank.MockBankProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Şu anki mod ve moda bağlı küçük durum (FLAKY sayacı, SLOW gecikmesi).
 *
 * volatile: bir thread'in yazdığı değeri diğer thread'lerin hemen görmesini sağlar. Mod, admin isteğiyle
 * bir thread'de değişir, API isteklerini işleyen başka thread'lerde okunur.
 */
@Component
public class ModeState {

    private final Duration defaultSlowDelay;
    private volatile Mode mode = Mode.NORMAL;
    private volatile Duration slowDelay;
    // AtomicLong: birden çok thread aynı anda artırsa bile sayı kaybolmaz (long++ bunu garanti etmez).
    private final AtomicLong flakyCounter = new AtomicLong();

    public ModeState(MockBankProperties properties) {
        this.defaultSlowDelay = properties.slowDelay();
        this.slowDelay = defaultSlowDelay;
    }

    public Mode mode() {
        return mode;
    }

    public Duration slowDelay() {
        return slowDelay;
    }

    /**
     * Modu değiştirir.
     *
     * @param slowDelay SLOW modunun gecikmesi; null ise application.yml'daki varsayılan
     */
    public synchronized void set(Mode mode, Duration slowDelay) {
        this.slowDelay = slowDelay == null ? defaultSlowDelay : slowDelay;
        this.flakyCounter.set(0);
        this.mode = mode;
    }

    /** NORMAL moda ve varsayılan gecikmeye döner. */
    public void reset() {
        set(Mode.NORMAL, null);
    }

    /**
     * FLAKY modunda bu istek 503 almalı mı? Sayaç 0'dan başlar: 1., 3., 5. ... istek başarısız, 2., 4. ...
     * başarılı. Böylece TestHub'da "1 tekrar" ayarlı bir GET ilk denemede 503 alır, tekrarında geçer.
     */
    public boolean shouldFailNow() {
        return mode == Mode.FLAKY && flakyCounter.getAndIncrement() % 2 == 0;
    }

    /**
     * SLOW modundaysa yanıtı geciktirir. İşlem (transfer kaydı, bakiye hareketi) bu çağrıdan ÖNCE yapılmış
     * olmalı: amaç "istek ulaştı, işlem yapıldı ama yanıt gelmedi" durumunu üretmek.
     */
    public void delayIfSlow() {
        if (mode != Mode.SLOW) {
            return;
        }
        try {
            Thread.sleep(slowDelay);
        } catch (InterruptedException e) {
            // Uygulama kapanırken uyuyan thread kesilebilir. "Kesildi" bilgisini kaybetmemek için bayrağı geri koyuyoruz.
            Thread.currentThread().interrupt();
        }
    }
}
