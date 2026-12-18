package com.demir.testhub.audit;

/** İşlemin yapıldığı şeyin türü. */
public enum AuditTargetType {
    PROJECT,
    ENVIRONMENT,
    API_SPEC,
    TEST_CASE,
    SCENARIO,
    TEST_SUITE,
    /** API Explorer isteği (kalıcı bir kaydı yok, target_id boş) */
    EXPLORER_REQUEST,
    /** Çalıştırma geçmişinin bütünü (tek bir kayıt değil, target_id boş) */
    RUN_HISTORY,
    /** Bir testin bir ortamdaki regresyon referansı (target_id: testin id'si) */
    REGRESSION_BASELINE,
    /** Zamanlanmış çalıştırma (bir takımı cron'a göre çalıştıran kayıt) */
    SCHEDULE,
    /** Veri seti (senaryoyu satır satır çalıştıran girdi tablosu) */
    DATASET,
    /** TestHub kullanıcısı */
    USER,
    /** Bir kullanıcının bir API'deki rolü (target_id: kullanıcının id'si) */
    MEMBER,
    /** CI erişim anahtarı */
    API_TOKEN
}
