package com.demir.testhub.scenario;

/** Senaryo adımının türü (V20). */
public enum StepType {
    /** Bir test çalıştırır: HTTP isteği, doğrulamalar, değişken çekme. */
    REQUEST,
    /** Belirtilen süre bekler (en fazla StepRules.MAX_DELAY_MS). */
    DELAY,
    /** Formüllerle değişken hesaplar; sonuçlar sonraki adımlarda {{steps.anahtar.ad}} ve {{ad}} ile kullanılır. */
    SET_VARIABLE
}
