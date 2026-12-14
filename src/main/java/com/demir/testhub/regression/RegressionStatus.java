package com.demir.testhub.regression;

/** Bir çalıştırmadaki regresyon kontrolünün sonucu. Yalnızca FAILED testi başarısız yapar. */
public enum RegressionStatus {
    /** Bu test ve ortam için referans yoktu; bu (başarılı) yanıt referans olarak kaydedildi */
    BASELINE_CREATED,
    /** Referansla karşılaştırıldı, kırıcı fark yok (eklenen alanlar olabilir) */
    PASSED,
    /** Referansla karşılaştırıldı, kırıcı fark var: regresyon */
    FAILED,
    /** Karşılaştırma yapılamadı (referans yok ve test geçmedi, gövde kesildi...); nedeni message'da */
    NOT_COMPARED
}
