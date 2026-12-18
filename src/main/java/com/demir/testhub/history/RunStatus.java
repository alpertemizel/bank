package com.demir.testhub.history;

/**
 * Bir çalıştırmanın yaşam döngüsündeki yeri (V25, Faz 6a). Veritabanına adıyla yazılır.
 *
 * RUNNING ─┬─> COMPLETED    (bitti; geçti/kaldı "passed" alanında)
 *          ├─> CANCELLED    (kullanıcı iptal etti)
 *          └─> INTERRUPTED  (uygulama kapandı ya da beklenmeyen bir hata oldu)
 */
public enum RunStatus {
    /** Sürüyor; sonucu henüz yok. */
    RUNNING,
    /** Bitti. V25'ten önceki bütün kayıtlar da böyle. */
    COMPLETED,
    /** Kullanıcı iptal etti; o ana kadar çalışanların sonucu saklı, kalanlar çalıştırılmadı. */
    CANCELLED,
    /** Yarıda kaldı: uygulama kapandı ya da beklenmeyen bir hata oldu. Sonuç olmayabilir. */
    INTERRUPTED;

    /** Ekranda ve denetim kaydında: "İPTAL EDİLDİ". COMPLETED için geçti/kaldı ayrıca yazılır. */
    public String label() {
        return switch (this) {
            case RUNNING -> "SÜRÜYOR";
            case COMPLETED -> "TAMAMLANDI";
            case CANCELLED -> "İPTAL EDİLDİ";
            case INTERRUPTED -> "YARIDA KALDI";
        };
    }
}
