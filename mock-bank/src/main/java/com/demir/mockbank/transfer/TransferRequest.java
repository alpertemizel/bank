package com.demir.mockbank.transfer;

import java.math.BigDecimal;

/**
 * POST /api/transfers gövdesi.
 *
 * <pre>
 * {"sourceAccountId": "ACC-1001", "targetAccountId": "ACC-2001",
 *  "amount": 1000, "currency": "KGS", "description": "Kira"}
 * </pre>
 *
 * Alanlar burada doğrulanmaz (ör. @NotNull yok): her ihlalin bankaya özgü bir hata kodu var
 * (INVALID_AMOUNT, INVALID_CURRENCY ...) ve bunlar {@link TransferService}'te tek yerde üretilir.
 */
public record TransferRequest(String sourceAccountId,
                              String targetAccountId,
                              BigDecimal amount,
                              String currency,
                              String description) {
}
