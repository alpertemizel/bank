package com.demir.testhub.scenario;

/**
 * Adımın senaryodaki bölümü (V23). Senaryoda önce ana adımlar, sonra temizlik adımları gelir.
 */
public enum StepPhase {
    /** Ana adım: senaryonun asıl işi. Biri kalırsa kalan ana adımlar çalışmaz. */
    MAIN,
    /**
     * Temizlik adımı (Faz 4c): ana adımlar nasıl biterse bitsin en sonda çalışır, Java'daki finally bloğu gibi.
     * Ör. senaryonun oluşturduğu test ödemesini siler. Biri kalırsa diğerleri yine çalışır; sonuçları senaryonun
     * sonucunu değiştirmez, yalnızca uyarı verir.
     */
    CLEANUP
}
