package com.demir.testhub.report;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * JUnit XML raporunun bellekteki hali; XML'e JUnitXmlWriter çevirir.
 *
 * JUnit XML, test sonuçlarının ortak dosya biçimi: Java'nın JUnit'i başlattı, bugün GitLab, Jenkins ve IDE'ler hangi
 * dille yazılmış olursa olsun test sonuçlarını bu biçimde okur. Yapısı: rapor → test grupları (testsuite) → testler
 * (testcase); kalan testin içinde neden kaldığı yazar.
 */
record JUnitReport(String name, long durationMs, List<Suite> suites) {

    /**
     * @param properties çalıştırma numarası, ortam gibi bilgiler
     * @param note       sonucu değiştirmeyen uyarı (ör. temizlik tamamlanamadı); yoksa null
     */
    record Suite(String name, Instant startedAt, long durationMs, Map<String, String> properties, List<Case> cases,
                 String note) {
    }

    /**
     * @param className testin ait olduğu API ya da senaryo. GitLab bir testi iki pipeline arasında className + name ile
     *                  eşleştirir ("bu test yeni mi kaldı?"); bu yüzden ikisi de çalıştırmadan çalıştırmaya aynı kalmalı.
     * @param message   tek satırlık neden; geçen testte null
     * @param details   ayrıntı (kalan doğrulamalar, istek); yoksa null
     */
    record Case(String className, String name, long durationMs, Outcome outcome, String message, String details) {
    }

    /**
     * FAILED: istek gitti ama beklenen olmadı (doğrulama kaldı). ERROR: test sonucuna varılamadı (istek gönderilemedi,
     * sonuç belirsiz, çalıştırma yarıda kaldı). JUnit bu ikisini ayırır; CI ikisinde de işi başarısız sayar.
     */
    enum Outcome { PASSED, FAILED, ERROR, SKIPPED }

    /** Rapor CI'ı kırmızı yapar mı? */
    boolean hasProblems() {
        return suites.stream().flatMap(s -> s.cases().stream())
                .anyMatch(c -> c.outcome() == Outcome.FAILED || c.outcome() == Outcome.ERROR);
    }
}
