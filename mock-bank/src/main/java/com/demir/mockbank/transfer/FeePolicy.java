package com.demir.mockbank.transfer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Set;

/**
 * Transfer masrafı kuralı: tutarın %1'i, ama para birimine göre bir alt sınırdan az değil.
 *
 * <pre>
 * 1.000 KGS  → %1 = 10,00   → alt sınır 10 → masraf 10,00
 * 5.000 KGS  → %1 = 50,00                  → masraf 50,00
 * 1 KGS      → %1 = 0,01    → alt sınır 10 → masraf 10,00
 * </pre>
 *
 * TestHub senaryosundaki iş doğrulaması bu masrafı yanıttaki "fee" alanından okur:
 * son bakiye = ilk bakiye − tutar − masraf.
 */
final class FeePolicy {

    static final BigDecimal RATE = new BigDecimal("0.01");

    /** Desteklenen para birimleri ve her birinin en düşük masrafı. */
    private static final Map<String, BigDecimal> MINIMUM_FEE = Map.of(
            "KGS", new BigDecimal("10.00"),
            "RUB", new BigDecimal("10.00"),
            "USD", new BigDecimal("1.00"),
            "EUR", new BigDecimal("1.00"));

    private FeePolicy() {
    }

    static Set<String> supportedCurrencies() {
        return MINIMUM_FEE.keySet();
    }

    /** Kuruş hassasiyetinde (2 hane) masraf. Yarım kuruş yukarı yuvarlanır (HALF_UP: 0,005 → 0,01). */
    static BigDecimal feeFor(BigDecimal amount, String currency) {
        BigDecimal percentage = amount.multiply(RATE).setScale(2, RoundingMode.HALF_UP);
        return percentage.max(MINIMUM_FEE.get(currency));
    }
}
