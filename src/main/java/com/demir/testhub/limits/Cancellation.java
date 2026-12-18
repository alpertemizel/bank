package com.demir.testhub.limits;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Bir çalıştırmanın "dur" işareti (iptal), Faz 6a.
 *
 * Çalıştırmayı yürüten thread ile iptal isteğini getiren thread (kullanıcının "İptal" isteği) farklıdır; ikisi bu
 * nesneyi paylaşır. Alanlar "volatile": bir thread'in yazdığı değeri diğer thread hemen görsün (yoksa işlemci
 * önbelleğindeki eski değeri okuyabilirdi).
 *
 * İptal "nazik"tir (cooperative): motor her adımdan önce RunDeadline.isOver() ile sorar; beklerken (Bekle adımı,
 * sorgulama aralığı, tekrar deneme) uyandırılır. Sürmekte olan HTTP isteği YARIDA KESİLMEZ: veriyi değiştiren bir
 * POST yarıda kesilseydi işlemin yapılıp yapılmadığı bilinmezdi (BELİRSİZ sonuç). İstek bitince, en fazla zaman
 * aşımı kadar sonra, çalıştırma durur.
 *
 * Bu nesne yalnızca işareti taşır; iptal mesajlarını RunDeadline yazar.
 */
public final class Cancellation {

    /** İptalin nedeni. Geçmişte farklı görünür: kullanıcı iptali CANCELLED, kapanış INTERRUPTED. */
    public enum Cause {
        /** Kullanıcı "İptal"e bastı (POST /api/runs/{id}/cancel) */
        USER,
        /** Uygulama kapanıyor; süren çalıştırmalar bir sonraki adımda durur */
        SHUTDOWN
    }

    // CountDownLatch: "sayacı sıfıra inince kapı açılır" nesnesi. Sayaç 1; iptal onu 0 yapar. Bekleyen thread
    // await(süre) ile uyur: süre dolarsa ya da kapı açılırsa (iptal) uyanır. Thread.sleep'ten farkı bu: dışarıdan
    // uyandırılabilir.
    private final CountDownLatch signal = new CountDownLatch(1);
    private volatile Cause cause;
    private volatile Instant requestedAt;
    // Motor iptal yüzünden gerçekten bir şeyi çalıştırmadı mı? İptal son adım bittikten sonra gelirse çalıştırma
    // aslında tamamlanmıştır; o zaman "iptal edildi" değil "tamamlandı" sayılır.
    private volatile boolean honored;

    /**
     * İptal ister. Aynı çalıştırma iki kez iptal edilirse ilki geçerli kalır.
     *
     * @return ilk istekse true (denetim kaydı yalnızca ilkinde yazılır)
     */
    public synchronized boolean cancel(Cause cause) {
        if (this.cause != null) {
            return false;
        }
        this.requestedAt = Instant.now();
        this.cause = cause;
        signal.countDown();
        return true;
    }

    public boolean isRequested() {
        return cause != null;
    }

    /** İptal istenmediyse null. */
    public Cause cause() {
        return cause;
    }

    /** İptalin istendiği an; istenmediyse null. */
    public Instant requestedAt() {
        return requestedAt;
    }

    /** İptal yüzünden en az bir şey (adım, iterasyon, bekleme, tekrar deneme) çalıştırılmadı mı? */
    public boolean wasHonored() {
        return honored;
    }

    /** Mesajlarda geçen neden: "Çalıştırma iptal edildi" ya da "Uygulama kapanıyor". */
    public String reason() {
        return cause == Cause.SHUTDOWN ? "Uygulama kapanıyor" : "Çalıştırma iptal edildi";
    }

    /** RunDeadline çağırır: motor iptali gördü ve bir şeyi çalıştırmadı. */
    void honor() {
        honored = true;
    }

    /**
     * wait kadar bekler; iptal istenirse hemen uyanır.
     *
     * @return true: sürenin tamamı beklendi; false: iptal yüzünden yarıda kaldı
     * @throws InterruptedException thread kesildi (Java'nın kendi "dur" işareti; uygulama zorla kapatılıyor)
     */
    boolean sleep(Duration wait) throws InterruptedException {
        if (signal.await(wait.toNanos(), TimeUnit.NANOSECONDS)) {
            honored = true;
            return false;
        }
        return true;
    }
}
