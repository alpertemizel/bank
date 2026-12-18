package com.demir.mockbank.account;

import java.math.BigDecimal;

/**
 * Bir banka hesabı. Yalnızca {@link AccountStore} değiştirir (bakiye setter'ı paket içine kapalı).
 *
 * Para tutarları her zaman BigDecimal: double 0.1 + 0.2'yi 0.30000000000000004 yapar, bankada kabul edilmez.
 */
class Account {

    private final String id;
    private final String accountNumber;
    private final String ownerName;
    private final String currency;
    private BigDecimal balance;

    Account(String id, String accountNumber, String ownerName, String currency, BigDecimal balance) {
        this.id = id;
        this.accountNumber = accountNumber;
        this.ownerName = ownerName;
        this.currency = currency;
        this.balance = balance;
    }

    String id() {
        return id;
    }

    String currency() {
        return currency;
    }

    BigDecimal balance() {
        return balance;
    }

    void setBalance(BigDecimal balance) {
        this.balance = balance;
    }

    AccountSnapshot snapshot() {
        return new AccountSnapshot(id, accountNumber, ownerName, currency, balance);
    }
}
