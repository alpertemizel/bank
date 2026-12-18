package com.demir.mockbank.account;

import com.demir.mockbank.admin.Mode;
import com.demir.mockbank.admin.ModeState;
import com.demir.mockbank.common.BankException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/**
 * Hesap uç noktaları.
 *
 * Hesap listesi ve hesap detayı bakiye İÇERMEZ; bakiye ayrı adresten okunur. Böylece liste her transferde
 * değişmez ve TestHub'ın regresyon karşılaştırması (referans yanıtla fark) yalnızca gerçek sözleşme
 * değişikliğinde (V2 modu) uyarı verir.
 */
@RestController
@RequestMapping("/api/accounts")
class AccountController {

    /** Normal yanıt biçimi. */
    record AccountResponse(String id, String accountNumber, String ownerName, String currency, String status) {
        static AccountResponse from(AccountSnapshot a) {
            return new AccountResponse(a.id(), a.accountNumber(), a.ownerName(), a.currency(), "ACTIVE");
        }
    }

    /** V2 modunda (sözleşme değişmiş gibi): accountNumber → number, currency metin → nesne. */
    record AccountResponseV2(String id, String number, String ownerName, CurrencyRef currency, String status) {
        record CurrencyRef(String code) {
        }

        static AccountResponseV2 from(AccountSnapshot a) {
            return new AccountResponseV2(a.id(), a.accountNumber(), a.ownerName(), new CurrencyRef(a.currency()), "ACTIVE");
        }
    }

    /** {"accounts": [...]}: liste bir nesnenin içinde; ileride sayfa bilgisi gibi alanlar eklenebilir. */
    record AccountList(List<?> accounts) {
    }

    record BalanceResponse(String accountId, String currency, BigDecimal balance) {
    }

    private final AccountStore accountStore;
    private final ModeState modeState;

    AccountController(AccountStore accountStore, ModeState modeState) {
        this.accountStore = accountStore;
        this.modeState = modeState;
    }

    @GetMapping
    AccountList list() {
        boolean v2 = modeState.mode() == Mode.V2;
        return new AccountList(accountStore.list().stream()
                .map(a -> v2 ? AccountResponseV2.from(a) : AccountResponse.from(a))
                .toList());
    }

    // Dönüş tipi Object: moda göre iki farklı record'dan biri döner; Spring ikisini de JSON'a çevirir.
    @GetMapping("/{accountId}")
    Object get(@PathVariable String accountId) {
        AccountSnapshot account = require(accountId);
        return modeState.mode() == Mode.V2 ? AccountResponseV2.from(account) : AccountResponse.from(account);
    }

    @GetMapping("/{accountId}/balance")
    BalanceResponse balance(@PathVariable String accountId) {
        AccountSnapshot account = require(accountId);
        return new BalanceResponse(account.id(), account.currency(), account.balance());
    }

    private AccountSnapshot require(String accountId) {
        return accountStore.find(accountId)
                .orElseThrow(() -> BankException.notFound("ACCOUNT_NOT_FOUND", "Hesap bulunamadı: " + accountId));
    }
}
