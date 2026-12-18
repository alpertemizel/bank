package com.demir.mockbank.transfer;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Transfer yanıtı.
 *
 * @JsonInclude(NON_NULL): değeri null olan alanlar JSON'a hiç yazılmaz (ör. onaylanmamış transferde
 * "confirmedAt" görünmez). Yanıt daha okunur olur.
 *
 * @param totalDebit gönderen hesaptan düşen toplam = amount + fee
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TransferResponse(String transactionId,
                               TransferStatus status,
                               String sourceAccountId,
                               String targetAccountId,
                               BigDecimal amount,
                               BigDecimal fee,
                               BigDecimal totalDebit,
                               String currency,
                               String description,
                               String failureReason,
                               Instant createdAt,
                               Instant confirmedAt,
                               Instant completedAt) {

    static TransferResponse from(Transfer t) {
        return new TransferResponse(t.transactionId(), t.status(), t.sourceAccountId(), t.targetAccountId(),
                t.amount(), t.fee(), t.totalDebit(), t.currency(), t.description(), t.failureReason(),
                t.createdAt(), t.confirmedAt(), t.completedAt());
    }
}
