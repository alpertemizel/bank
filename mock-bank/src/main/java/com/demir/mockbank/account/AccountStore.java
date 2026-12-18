package com.demir.mockbank.account;

import com.demir.mockbank.common.BankException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Hesapları ve bakiyeleri bellekte tutar. Veritabanı yerine geçen sınıf.
 *
 * Eşzamanlılık: Aynı anda birden çok istek gelebilir (TestHub takımları paralel çalıştırabilir). Bakiyeyi
 * değiştiren ya da okuyan her metot "synchronized": aynı anda yalnızca bir thread girer. Böylece iki
 * transfer aynı bakiyeyi okuyup ikisi de "yeterli" sanamaz.
 *
 * Dışarıya {@link Account} nesnesinin kendisi değil, değişmez kopyası ({@link AccountSnapshot}) verilir:
 * kopyayı alan kod bakiyeyi kilidin dışında değiştiremez.
 */
@Component
public class AccountStore {

    // LinkedHashMap: eklenme sırasını korur; hesap listesi her seferinde aynı sırada döner
    // (TestHub'da "$.accounts[0]" hep aynı hesabı gösterir, regresyon karşılaştırması da sabit kalır).
    private final Map<String, Account> accounts = new LinkedHashMap<>();

    public AccountStore() {
        reset();
    }

    /**
     * Başlangıç verisine döner. Tüm veriler SENTETİKTİR: hesap numaraları gerçek bir bankanın biçimini
     * taklit etmez ("999" ile başlar), sahipler gerçek kişiler değildir.
     */
    public synchronized void reset() {
        accounts.clear();
        add(new Account("ACC-1001", "9990001001", "Test Müşteri Bir", "KGS", new BigDecimal("50000.00")));
        add(new Account("ACC-1002", "9990001002", "Test Müşteri Bir", "USD", new BigDecimal("1000.00")));
        add(new Account("ACC-2001", "9990002001", "Test Müşteri İki", "KGS", new BigDecimal("10000.00")));
    }

    public synchronized List<AccountSnapshot> list() {
        return accounts.values().stream().map(Account::snapshot).toList();
    }

    public synchronized Optional<AccountSnapshot> find(String accountId) {
        return Optional.ofNullable(accounts.get(accountId)).map(Account::snapshot);
    }

    /**
     * Para hareketi: {@code fromId} hesabından {@code debit} düşer, {@code toId} hesabına {@code credit} eklenir.
     * İkisi farklı olabilir: transferde masraf gönderenden düşer ama alıcıya geçmez (bankaya kalır).
     *
     * Kontrol ve hareket aynı kilit içinde yapılır; arada başka bir transfer araya giremez.
     *
     * @throws BankException INSUFFICIENT_FUNDS: gönderen hesabın bakiyesi yetmiyorsa (hiçbir şey değişmez)
     */
    public synchronized void move(String fromId, String toId, BigDecimal debit, BigDecimal credit) {
        Account from = require(fromId);
        Account to = require(toId);
        if (from.balance().compareTo(debit) < 0) {
            throw BankException.unprocessable("INSUFFICIENT_FUNDS",
                    "Bakiye yetersiz: " + from.id() + " hesabında " + from.balance() + " " + from.currency()
                            + " var, " + debit + " gerekli.");
        }
        from.setBalance(from.balance().subtract(debit));
        to.setBalance(to.balance().add(credit));
    }

    private Account require(String accountId) {
        Account account = accounts.get(accountId);
        if (account == null) {
            throw BankException.unprocessable("ACCOUNT_NOT_FOUND", "Hesap bulunamadı: " + accountId);
        }
        return account;
    }

    private void add(Account account) {
        accounts.put(account.id(), account);
    }
}
