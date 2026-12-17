package com.demir.testhub.scenario;

/** Senaryo adımının türü (V20, V22). */
public enum StepType {
    /** Bir test çalıştırır: HTTP isteği, doğrulamalar, değişken çekme. */
    REQUEST,
    /** Belirtilen süre bekler (en fazla StepRules.MAX_DELAY_MS). */
    DELAY,
    /** Formüllerle değişken hesaplar; sonuçlar sonraki adımlarda {{steps.anahtar.ad}} ve {{ad}} ile kullanılır. */
    SET_VARIABLE,
    /**
     * "Sorgula" (V22): bir GET testini, koşulu doğru çıkana kadar aralıklarla tekrar çalıştırır; ör. ödemenin durumu
     * COMPLETED olana kadar her 2 sn. Çıktıları test adımınınkiyle aynı (httpStatus ve çekilen değişkenler).
     */
    POLL;

    /** Bu tür bir test çalıştırıyor mu (test_case_id dolu mu)? Test adımı ve sorgula adımı. */
    public boolean runsTest() {
        return this == REQUEST || this == POLL;
    }
}
