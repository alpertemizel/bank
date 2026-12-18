package com.demir.mockbank.account;

import java.math.BigDecimal;

/**
 * Bir hesabın belli bir andaki değişmez kopyası. Record olduğu için alanları sonradan değiştirilemez;
 * kilidin dışına güvenle verilebilir.
 */
public record AccountSnapshot(String id, String accountNumber, String ownerName, String currency, BigDecimal balance) {
}
