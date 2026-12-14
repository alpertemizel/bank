package com.demir.testhub.regression;

/**
 * Referans yanıtla yeni yanıt arasındaki fark türü.
 *
 * ADDED dışındaki her fark "kırıcıdır" (breaking): o yanıtı kullanan bir istemci bozulabilir.
 * Yeni bir alanın eklenmesi ise genelde geriye uyumludur; gösterilir ama testi düşürmez.
 */
public enum DifferenceType {
    /** HTTP durum kodu değişti (200 → 500) */
    STATUS_CHANGED(true),
    /** Referansta olan alan yeni yanıtta yok */
    MISSING(true),
    /** Yeni yanıtta referansta olmayan bir alan var */
    ADDED(false),
    /** Alanın değeri değişti */
    CHANGED(true),
    /** Alanın türü değişti (sayı → metin, nesne → dizi...) */
    TYPE_CHANGED(true),
    /** Gövde JSON değil ve metin olarak farklı */
    BODY_CHANGED(true);

    private final boolean breaking;

    DifferenceType(boolean breaking) {
        this.breaking = breaking;
    }

    public boolean isBreaking() {
        return breaking;
    }
}
