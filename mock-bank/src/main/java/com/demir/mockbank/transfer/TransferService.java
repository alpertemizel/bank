package com.demir.mockbank.transfer;

import com.demir.mockbank.MockBankProperties;
import com.demir.mockbank.account.AccountSnapshot;
import com.demir.mockbank.account.AccountStore;
import com.demir.mockbank.common.BankException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Transfer iş kuralları: oluşturma, onaylama, iptal/iade.
 *
 * Tüm public metotlar "synchronized": bir transferin durumu ve hesap bakiyeleri birlikte değişir; aynı
 * transfere aynı anda iki onay gelirse yalnızca biri geçer.
 */
@Service
public class TransferService {

    /** Bundan büyük tutarlar reddedilir (aşırı büyük sayılarla hesap yapmayı da önler). */
    static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000000");
    // Idempotency-Key: harf, rakam ve "_ . : -"; en fazla 100 karakter (UUID rahatça sığar).
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9_.:-]{1,100}$");

    /** Oluşturma sonucu. replayed: aynı Idempotency-Key ile gelen tekrar; yeni transfer açılmadı. */
    public record CreateResult(TransferResponse transfer, boolean replayed) {
    }

    // Bir Idempotency-Key'in hangi istekle hangi transferi oluşturduğu.
    private record IdempotencyEntry(TransferRequest request, String transactionId) {
    }

    private final Map<String, Transfer> transfers = new HashMap<>();
    private final Map<String, IdempotencyEntry> idempotencyKeys = new HashMap<>();
    private final AccountStore accountStore;
    private final MockBankProperties properties;
    private final Clock clock;

    public TransferService(AccountStore accountStore, MockBankProperties properties, Clock clock) {
        this.accountStore = accountStore;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Transferi PENDING durumunda oluşturur. Para henüz hareket etmez; {@link #confirm} ile hareket eder.
     *
     * Idempotency-Key nedir? İstemcinin her yeni işlem için ürettiği benzersiz anahtar. Yanıt kaybolursa
     * (zaman aşımı) istemci AYNI anahtarla tekrar gönderir; banka ikinci bir transfer açmaz, ilkini döner.
     * Böylece "para iki kez gitti mi?" sorusu ortadan kalkar. Anahtarsız istekler her seferinde yeni transfer açar.
     */
    public synchronized CreateResult create(TransferRequest request, String idempotencyKey) {
        if (idempotencyKey != null) {
            if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
                throw BankException.badRequest("INVALID_IDEMPOTENCY_KEY",
                        "Idempotency-Key 1-100 karakter olmalı; yalnızca harf, rakam ve _ . : - içerebilir.");
            }
            IdempotencyEntry previous = idempotencyKeys.get(idempotencyKey);
            if (previous != null) {
                if (!previous.request().equals(normalize(request))) {
                    throw BankException.unprocessable("IDEMPOTENCY_KEY_REUSED",
                            "Bu Idempotency-Key farklı bir istekle daha önce kullanılmış.");
                }
                Transfer existing = transfers.get(previous.transactionId());
                existing.refresh(clock.instant());
                return new CreateResult(TransferResponse.from(existing), true);
            }
        }

        BigDecimal amount = validAmount(request.amount());
        String currency = validCurrency(request.currency());
        AccountSnapshot source = requireAccount(request.sourceAccountId(), "sourceAccountId");
        AccountSnapshot target = requireAccount(request.targetAccountId(), "targetAccountId");
        if (source.id().equals(target.id())) {
            throw BankException.unprocessable("SAME_ACCOUNT", "Gönderen ve alıcı hesap aynı olamaz.");
        }
        if (!currency.equals(source.currency()) || !currency.equals(target.currency())) {
            throw BankException.unprocessable("CURRENCY_MISMATCH", "Para birimi iki hesabınkiyle aynı olmalı: "
                    + source.id() + " " + source.currency() + ", " + target.id() + " " + target.currency() + ".");
        }
        BigDecimal fee = FeePolicy.feeFor(amount, currency);
        BigDecimal totalDebit = amount.add(fee);
        // Oluştururken de bakılır: işlem baştan yapılamayacaksa beklemeye almanın anlamı yok.
        // Onay anında yeniden bakılır (arada bakiye değişmiş olabilir).
        if (source.balance().compareTo(totalDebit) < 0) {
            throw BankException.unprocessable("INSUFFICIENT_FUNDS", "Bakiye yetersiz: " + source.id() + " hesabında "
                    + source.balance() + " " + currency + " var, tutar + masraf = " + totalDebit + " " + currency + ".");
        }

        String transactionId = "TRX-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        String description = request.description() == null ? null : truncate(request.description(), 140);
        Transfer transfer = new Transfer(transactionId, source.id(), target.id(), amount, fee, currency,
                description, clock.instant());
        transfers.put(transactionId, transfer);
        if (idempotencyKey != null) {
            idempotencyKeys.put(idempotencyKey, new IdempotencyEntry(normalize(request), transactionId));
        }
        return new CreateResult(TransferResponse.from(transfer), false);
    }

    public synchronized TransferResponse get(String transactionId) {
        Transfer transfer = requireTransfer(transactionId);
        transfer.refresh(clock.instant());
        return TransferResponse.from(transfer);
    }

    /**
     * PENDING transferi onaylar: tutar + masraf gönderenden düşer, tutar alıcıya geçer, durum PROCESSING olur.
     * {@code processing-delay} kadar sonra SUCCESS'e döner (TestHub "Sorgula" adımıyla bunu bekler).
     *
     * @throws BankException INSUFFICIENT_FUNDS: bakiye onay anında yetmiyor; transfer FAILED olur
     */
    public synchronized TransferResponse confirm(String transactionId) {
        Instant now = clock.instant();
        Transfer transfer = requireTransfer(transactionId);
        transfer.refresh(now);
        if (transfer.status() != TransferStatus.PENDING) {
            throw BankException.conflict("INVALID_TRANSFER_STATE",
                    "Yalnızca PENDING durumundaki transfer onaylanabilir; bu transfer " + transfer.status() + ".");
        }
        try {
            accountStore.move(transfer.sourceAccountId(), transfer.targetAccountId(), transfer.totalDebit(), transfer.amount());
        } catch (BankException e) {
            transfer.markFailed(e.getErrorCode());
            throw e;
        }
        transfer.markProcessing(now, now.plus(properties.processingDelay()));
        transfer.refresh(now); // processing-delay 0 ise hemen SUCCESS
        return TransferResponse.from(transfer);
    }

    /**
     * İptal ya da geri alma (test ortamı kolaylığı; senaryoların temizlik adımı için):
     * PENDING → CANCELLED (para hareket etmemişti); SUCCESS → REVERSED (tutar alıcıdan geri alınır,
     * tutar + masraf gönderene iade edilir). Böylece aynı senaryo bakiyeyi tüketmeden defalarca çalışır.
     */
    public synchronized TransferResponse cancel(String transactionId) {
        Transfer transfer = requireTransfer(transactionId);
        transfer.refresh(clock.instant());
        switch (transfer.status()) {
            case PENDING -> transfer.markCancelled();
            case SUCCESS -> {
                try {
                    accountStore.move(transfer.targetAccountId(), transfer.sourceAccountId(),
                            transfer.amount(), transfer.totalDebit());
                } catch (BankException e) {
                    throw BankException.conflict("REVERSAL_NOT_POSSIBLE",
                            "Alıcı hesabın bakiyesi iade için yetmiyor; transfer geri alınamadı.");
                }
                transfer.markReversed();
            }
            case PROCESSING -> throw BankException.conflict("TRANSFER_IN_PROGRESS",
                    "Transfer işleniyor; tamamlanınca (birkaç saniye) tekrar deneyin.");
            default -> throw BankException.conflict("INVALID_TRANSFER_STATE",
                    "Bu transfer iptal edilemez; durumu " + transfer.status() + ".");
        }
        return TransferResponse.from(transfer);
    }

    /** Tüm transferleri ve Idempotency-Key kayıtlarını siler. */
    public synchronized void reset() {
        transfers.clear();
        idempotencyKeys.clear();
    }

    /**
     * Tutar kuralları: dolu, sıfırdan büyük, en fazla {@link #MAX_AMOUNT}, en fazla 2 ondalık hane.
     *
     * Sıra önemli: büyüklük kontrolü ondalık kontrolünden ÖNCE. "1e999999999" gibi bir sayı BigDecimal'de
     * küçük yer kaplar, ama setScale gibi işlemler onu milyarlarca haneye açmaya çalışır ve sunucuyu kilitler.
     * compareTo ve stripTrailingZeros sayıyı açmadan çalışır.
     */
    private static BigDecimal validAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw BankException.unprocessable("INVALID_AMOUNT", "Tutar sıfırdan büyük olmalı.");
        }
        if (amount.compareTo(MAX_AMOUNT) > 0) {
            throw BankException.unprocessable("INVALID_AMOUNT", "Tutar en fazla " + MAX_AMOUNT.toPlainString() + " olabilir.");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw BankException.unprocessable("INVALID_AMOUNT", "Tutarda en fazla 2 ondalık hane olabilir.");
        }
        return amount.setScale(2, RoundingMode.UNNECESSARY); // 1000 → 1000.00 (yuvarlama gerekmez, kontrol edildi)
    }

    private static String validCurrency(String currency) {
        if (currency == null || !FeePolicy.supportedCurrencies().contains(currency)) {
            throw BankException.unprocessable("INVALID_CURRENCY", "Desteklenmeyen para birimi. Desteklenenler: "
                    + String.join(", ", FeePolicy.supportedCurrencies().stream().sorted().toList()) + ".");
        }
        return currency;
    }

    private AccountSnapshot requireAccount(String accountId, String field) {
        if (accountId == null || accountId.isBlank()) {
            throw BankException.badRequest("MISSING_FIELD", field + " zorunlu.");
        }
        return accountStore.find(accountId).orElseThrow(() ->
                BankException.unprocessable("ACCOUNT_NOT_FOUND", "Hesap bulunamadı (" + field + ")."));
    }

    private Transfer requireTransfer(String transactionId) {
        Transfer transfer = transfers.get(transactionId);
        if (transfer == null) {
            throw BankException.notFound("TRANSFER_NOT_FOUND", "Transfer bulunamadı.");
        }
        return transfer;
    }

    // Idempotency karşılaştırması için: 1000, 1000.0 ve 1000.00 aynı tutardır.
    private static TransferRequest normalize(TransferRequest r) {
        BigDecimal amount = r.amount() == null ? null : r.amount().stripTrailingZeros();
        return new TransferRequest(r.sourceAccountId(), r.targetAccountId(), amount, r.currency(), r.description());
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
