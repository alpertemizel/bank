package com.demir.testhub.history;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Süren bir çalıştırmanın ilerlemesi: "3/7 adım", "12/50 iterasyon" (Faz 6a).
 *
 * Motorun thread'i artırır, ekranın "durum ne?" isteği (başka bir thread) okur. AtomicInteger iki thread'in aynı
 * sayıyı güvenle paylaşması için: artırma tek, bölünmez bir işlemdir; yarım kalmış bir değer okunmaz.
 *
 * Yalnızca bellekte tutulur, veritabanına yazılmaz: sık değişir ve çalıştırma bitince anlamı kalmaz.
 */
public final class RunProgress {

    private final int total;
    private final String unit;
    private final AtomicInteger done = new AtomicInteger();

    /**
     * @param total toplam iş sayısı
     * @param unit  işin adı: "test", "adım" ya da "iterasyon"
     */
    public RunProgress(int total, String unit) {
        this.total = total;
        this.unit = unit;
    }

    /** Bir iş (test, adım ya da iterasyon) bitti. */
    public void advance() {
        done.incrementAndGet();
    }

    public int done() {
        return done.get();
    }

    public int total() {
        return total;
    }

    public String unit() {
        return unit;
    }
}
