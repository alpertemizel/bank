package com.demir.testhub.access;

/**
 * Adresteki numaranın neyi gösterdiği. Yetki hep API (project) üzerinden verilir; buradan "bu senaryo hangi API'lere
 * dokunuyor?" sorusuna geçilir (bkz. AccessRepository).
 */
public enum AccessTarget {
    PROJECT("API"),
    SCENARIO("Senaryo"),
    SUITE("Test seti"),
    SCHEDULE("Zamanlama"),
    RUN("Çalıştırma kaydı"),
    /** Veri setinin API'si yok; onu kullanan senaryoların API'lerine bakılır. Kullanan yoksa ANY_PROJECT gibi. */
    DATASET("Veri seti"),
    /** Belirli bir kayıt yok: kullanıcının en az bir API'de bu yetkisi olmalı. */
    ANY_PROJECT(null);

    private final String label;

    AccessTarget(String label) {
        this.label = label;
    }

    /** Servislerin verdiği 404 ile aynı mesaj: görme yetkisi olmayan, kaydın var olduğunu da anlamasın. */
    String notFoundMessage(Long id) {
        return label + " bulunamadı: " + id;
    }
}
