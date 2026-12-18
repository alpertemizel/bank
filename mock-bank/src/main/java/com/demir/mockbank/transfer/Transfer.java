package com.demir.mockbank.transfer;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Bir transfer kaydı. Yalnızca {@link TransferService} değiştirir, her zaman servisin kilidi altında.
 */
class Transfer {

    private final String transactionId;
    private final String sourceAccountId;
    private final String targetAccountId;
    private final BigDecimal amount;
    private final BigDecimal fee;
    private final String currency;
    private final String description;
    private final Instant createdAt;

    private TransferStatus status = TransferStatus.PENDING;
    private String failureReason;
    private Instant confirmedAt;
    private Instant completesAt; // PROCESSING'in SUCCESS'e döneceği an
    private Instant completedAt;

    Transfer(String transactionId, String sourceAccountId, String targetAccountId, BigDecimal amount,
             BigDecimal fee, String currency, String description, Instant createdAt) {
        this.transactionId = transactionId;
        this.sourceAccountId = sourceAccountId;
        this.targetAccountId = targetAccountId;
        this.amount = amount;
        this.fee = fee;
        this.currency = currency;
        this.description = description;
        this.createdAt = createdAt;
    }

    /**
     * PROCESSING süresi dolduysa SUCCESS yapar.
     *
     * Arka planda bir zamanlayıcı yerine "tembel" (lazy) yöntem: durum, transfer her okunduğunda saate
     * bakılarak güncellenir. Sonuç dışarıdan aynı görünür, ama thread ya da zamanlayıcı yönetmek gerekmez
     * ve testlerde saat ileri sarılarak beklemeden denenebilir.
     */
    void refresh(Instant now) {
        if (status == TransferStatus.PROCESSING && !now.isBefore(completesAt)) {
            status = TransferStatus.SUCCESS;
            completedAt = completesAt;
        }
    }

    void markProcessing(Instant now, Instant completesAt) {
        this.status = TransferStatus.PROCESSING;
        this.confirmedAt = now;
        this.completesAt = completesAt;
    }

    void markFailed(String reason) {
        this.status = TransferStatus.FAILED;
        this.failureReason = reason;
    }

    void markCancelled() {
        this.status = TransferStatus.CANCELLED;
    }

    void markReversed() {
        this.status = TransferStatus.REVERSED;
    }

    BigDecimal totalDebit() {
        return amount.add(fee);
    }

    String transactionId() {
        return transactionId;
    }

    String sourceAccountId() {
        return sourceAccountId;
    }

    String targetAccountId() {
        return targetAccountId;
    }

    BigDecimal amount() {
        return amount;
    }

    BigDecimal fee() {
        return fee;
    }

    String currency() {
        return currency;
    }

    String description() {
        return description;
    }

    Instant createdAt() {
        return createdAt;
    }

    TransferStatus status() {
        return status;
    }

    String failureReason() {
        return failureReason;
    }

    Instant confirmedAt() {
        return confirmedAt;
    }

    Instant completedAt() {
        return completedAt;
    }
}
