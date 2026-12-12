package com.demir.testhub.testcase;

/** Gerçek değerin beklenen değerle nasıl karşılaştırılacağı. */
public enum AssertionOperator {
    /** Eşit. İki taraf da sayıysa sayı olarak karşılaştırılır (10 = 10.0). */
    EQUALS,
    NOT_EQUALS,
    /** Metin içinde geçiyor. */
    CONTAINS,
    NOT_CONTAINS,
    /** Alan/başlık var (beklenen değer gerekmez). */
    EXISTS,
    NOT_EXISTS,
    /** Sayısal: gerçek < beklenen. */
    LESS_THAN,
    /** Sayısal: gerçek > beklenen. */
    GREATER_THAN,
    /** Düzenli ifade (regex) metnin bir yerinde eşleşiyor. */
    MATCHES
}
