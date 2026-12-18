package com.demir.testhub.history;

/**
 * Biten bir çalıştırmanın sonucu (Faz 6a). Durumu (tamamlandı / iptal edildi) RunLauncher ekler: motor iptalin
 * fark edilip edilmediğini bilmez, iptal işareti bilir.
 *
 * @param passedCount geçen test/adım/iterasyon sayısı (tek testte 0 ya da 1)
 * @param totalCount  toplam; genellikle başlarken bilinenle (NewRun.totalCount) aynı
 * @param result      ekrana dönen sonuç nesnesi; ZATEN MASKELİ olmalı
 */
public record RunOutcome(
        long durationMs,
        boolean passed,
        int passedCount,
        int totalCount,
        Object result
) {
}
