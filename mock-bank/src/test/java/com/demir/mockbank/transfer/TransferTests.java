package com.demir.mockbank.transfer;

import com.demir.mockbank.MockBankTestSupport;
import com.demir.mockbank.MutableClock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** /api/transfers: iş kuralları, yaşam döngüsü (PENDING → PROCESSING → SUCCESS), iptal/iade, idempotency. */
class TransferTests extends MockBankTestSupport {

    @Autowired
    TransferTests(MockMvcTester mvc, MutableClock clock) {
        super(mvc, clock);
    }

    @Test
    void createdTransferIsPendingWithFeeAndLocation() {
        MvcTestResult result = postJson("/api/transfers", token(), """
                {"sourceAccountId": "ACC-1001", "targetAccountId": "ACC-2001",
                 "amount": 5000, "currency": "KGS", "description": "Kira"}
                """);

        assertThat(result).hasStatus(201);
        String id = parseString(result, "transactionId");
        assertThat(id).matches("TRX-[0-9A-F]{12}");
        assertThat(result).headers().hasValue(HttpHeaders.LOCATION, "/api/transfers/" + id);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("PENDING");
        assertThat(result).bodyJson().extractingPath("$.description").isEqualTo("Kira");
        // Tutarlar her zaman 2 ondalık haneyle: 5000 → 5000.00; masraf %1 = 50.00
        assertThat(bodyOf(result)).contains("\"amount\":5000.00", "\"fee\":50.00", "\"totalDebit\":5050.00");
        assertThat(bodyOf(result)).doesNotContain("confirmedAt", "completedAt", "failureReason");
    }

    /**
     * Mimari belgenin 5. bölümündeki veri seti. HTTP durumu ve (hata varsa) errorCode.
     * Bu tablo TestHub'daki demo veri setinin de temelidir.
     */
    @ParameterizedTest(name = "{0}: {1} {2} → {3}")
    @CsvSource({
            "Geçerli transfer,     1000,      KGS, 201, ",
            "En düşük tutar,       1,         KGS, 201, ",
            "Sıfır tutar,          0,         KGS, 422, INVALID_AMOUNT",
            "Negatif tutar,        -500,      KGS, 422, INVALID_AMOUNT",
            "Yetersiz bakiye,      999999999, KGS, 422, INSUFFICIENT_FUNDS",
            "Geçersiz para birimi, 1000,      XXX, 422, INVALID_CURRENCY"
    })
    void architectureDocumentDataset(String name, String amount, String currency, int status, String errorCode) {
        MvcTestResult result = postJson("/api/transfers", token(), transferJson("ACC-1001", "ACC-2001", amount, currency));

        assertThat(result).hasStatus(status);
        if (errorCode == null) {
            assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("PENDING");
        } else {
            assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo(errorCode);
            assertThat(result).bodyJson().extractingPath("$.message").asString().isNotBlank();
        }
    }

    @Test
    void minimumFeeAppliesToSmallAmounts() {
        MvcTestResult result = postJson("/api/transfers", token(), transferJson("ACC-1001", "ACC-2001", "1", "KGS"));

        assertThat(bodyOf(result)).contains("\"amount\":1.00", "\"fee\":10.00", "\"totalDebit\":11.00");
    }

    @Test
    void amountRules() {
        String token = token();
        assertErrorCode(postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-2001", "10.005", "KGS")),
                422, "INVALID_AMOUNT");
        assertErrorCode(postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-2001", "10000000000000", "KGS")),
                422, "INVALID_AMOUNT");
        // Çok büyük üslü sayı: setScale'e ulaşmadan reddedilmeli (sunucuyu kilitlemeden, hemen).
        assertErrorCode(postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-2001", "1e999999999", "KGS")),
                422, "INVALID_AMOUNT");
        // Sondaki sıfırlar ondalık sayılmaz: 10.500 = 10.50
        assertThat(postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-2001", "10.500", "KGS"))).hasStatus(201);
    }

    @Test
    void accountRules() {
        String token = token();
        assertErrorCode(postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-1001", "100", "KGS")),
                422, "SAME_ACCOUNT");
        assertErrorCode(postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-1002", "100", "KGS")),
                422, "CURRENCY_MISMATCH");
        assertErrorCode(postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-9999", "100", "KGS")),
                422, "ACCOUNT_NOT_FOUND");
        assertErrorCode(postJson("/api/transfers", token, """
                {"targetAccountId": "ACC-2001", "amount": 100, "currency": "KGS"}
                """), 400, "MISSING_FIELD");
    }

    @Test
    void malformedBodyIs400() {
        String token = token();
        assertErrorCode(postJson("/api/transfers", token, "{bozuk"), 400, "MALFORMED_REQUEST");
        assertErrorCode(postJson("/api/transfers", token,
                "{\"sourceAccountId\": \"ACC-1001\", \"targetAccountId\": \"ACC-2001\", \"amount\": \"abc\", \"currency\": \"KGS\"}"),
                400, "MALFORMED_REQUEST");
    }

    @Test
    void confirmMovesMoneyAndCompletesAfterProcessingDelay() {
        String token = token();
        String id = createTransfer(token, "1000");

        // Oluşturmak parayı hareket ettirmez.
        assertBalance(token, "ACC-1001", "50000.00");

        MvcTestResult confirmed = post("/api/transfers/" + id + "/confirm", token);
        assertThat(confirmed).hasStatusOk();
        assertThat(confirmed).bodyJson().extractingPath("$.status").isEqualTo("PROCESSING");
        assertThat(confirmed).bodyJson().extractingPath("$.confirmedAt").isEqualTo("2026-12-18T09:00:00Z");

        // İş kuralı: son bakiye = ilk bakiye − tutar − masraf; alıcıya yalnızca tutar geçer.
        assertBalance(token, "ACC-1001", "48990.00");
        assertBalance(token, "ACC-2001", "11000.00");

        clock.advance(Duration.ofMillis(2999));
        assertThat(get("/api/transfers/" + id, token)).bodyJson().extractingPath("$.status").isEqualTo("PROCESSING");

        clock.advance(Duration.ofMillis(1));
        MvcTestResult done = get("/api/transfers/" + id, token);
        assertThat(done).bodyJson().extractingPath("$.status").isEqualTo("SUCCESS");
        assertThat(done).bodyJson().extractingPath("$.completedAt").isEqualTo("2026-12-18T09:00:03Z");
    }

    @Test
    void onlyPendingTransfersCanBeConfirmed() {
        String token = token();
        String id = createTransfer(token, "100");
        assertThat(post("/api/transfers/" + id + "/confirm", token)).hasStatusOk();

        assertErrorCode(post("/api/transfers/" + id + "/confirm", token), 409, "INVALID_TRANSFER_STATE");
        assertBalance(token, "ACC-1001", "49890.00"); // yalnızca bir kez düştü
    }

    @Test
    void confirmFailsWhenBalanceDroppedInTheMeantime() {
        String token = token();
        String first = createTransfer(token, "40000");
        String second = createTransfer(token, "9550"); // oluştururken 50000 vardı; 9550 + 95.50 masraf yetiyordu
        assertThat(post("/api/transfers/" + first + "/confirm", token)).hasStatusOk(); // 40400 düştü, 9600 kaldı

        assertErrorCode(post("/api/transfers/" + second + "/confirm", token), 422, "INSUFFICIENT_FUNDS");
        MvcTestResult failed = get("/api/transfers/" + second, token);
        assertThat(failed).bodyJson().extractingPath("$.status").isEqualTo("FAILED");
        assertThat(failed).bodyJson().extractingPath("$.failureReason").isEqualTo("INSUFFICIENT_FUNDS");
        assertBalance(token, "ACC-1001", "9600.00");
    }

    @Test
    void cancelPendingTransferMovesNoMoney() {
        String token = token();
        String id = createTransfer(token, "1000");

        MvcTestResult cancelled = post("/api/transfers/" + id + "/cancel", token);
        assertThat(cancelled).hasStatusOk();
        assertThat(cancelled).bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");
        assertBalance(token, "ACC-1001", "50000.00");
        assertErrorCode(post("/api/transfers/" + id + "/confirm", token), 409, "INVALID_TRANSFER_STATE");
    }

    @Test
    void cancelCompletedTransferReversesItIncludingTheFee() {
        String token = token();
        String id = createTransfer(token, "1000");
        post("/api/transfers/" + id + "/confirm", token);

        assertErrorCode(post("/api/transfers/" + id + "/cancel", token), 409, "TRANSFER_IN_PROGRESS");

        clock.advance(Duration.ofSeconds(3));
        MvcTestResult reversed = post("/api/transfers/" + id + "/cancel", token);
        assertThat(reversed).hasStatusOk();
        assertThat(reversed).bodyJson().extractingPath("$.status").isEqualTo("REVERSED");
        assertBalance(token, "ACC-1001", "50000.00");
        assertBalance(token, "ACC-2001", "10000.00");

        assertErrorCode(post("/api/transfers/" + id + "/cancel", token), 409, "INVALID_TRANSFER_STATE");
    }

    @Test
    void unknownTransferIs404() {
        assertErrorCode(get("/api/transfers/TRX-YOK", token()), 404, "TRANSFER_NOT_FOUND");
    }

    @Test
    void sameIdempotencyKeyReturnsTheSameTransfer() {
        String token = token();
        MvcTestResult first = createWithKey(token, "anahtar-1", "1000");
        MvcTestResult again = createWithKey(token, "anahtar-1", "1000.00"); // aynı tutar, farklı yazım

        assertThat(first).hasStatus(201);
        assertThat(first).headers().doesNotContainHeader("Idempotent-Replayed");
        assertThat(again).hasStatus(201);
        assertThat(again).headers().hasValue("Idempotent-Replayed", "true");
        assertThat(parseString(again, "transactionId")).isEqualTo(parseString(first, "transactionId"));

        // Farklı anahtar → yeni transfer.
        MvcTestResult other = createWithKey(token, "anahtar-2", "1000");
        assertThat(parseString(other, "transactionId")).isNotEqualTo(parseString(first, "transactionId"));
    }

    @Test
    void idempotencyKeyRules() {
        String token = token();
        createWithKey(token, "anahtar-1", "1000");

        assertErrorCode(createWithKey(token, "anahtar-1", "2000"), 422, "IDEMPOTENCY_KEY_REUSED");
        assertErrorCode(createWithKey(token, "boşluk var", "1000"), 400, "INVALID_IDEMPOTENCY_KEY");
    }

    @Test
    void resetRestoresBalancesAndForgetsTransfers() {
        String token = token();
        String id = createTransfer(token, "1000");
        post("/api/transfers/" + id + "/confirm", token);

        assertThat(mvc.post().uri("/admin/reset").exchange()).hasStatusOk();

        assertBalance(token, "ACC-1001", "50000.00");
        assertThat(get("/api/transfers/" + id, token)).hasStatus(404);
    }

    private MvcTestResult createWithKey(String token, String key, String amount) {
        return mvc.post().uri("/api/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(transferJson("ACC-1001", "ACC-2001", amount, "KGS"))
                .exchange();
    }

    private void assertBalance(String token, String accountId, String expected) {
        MvcTestResult result = get("/api/accounts/" + accountId + "/balance", token);
        assertThat(result).hasStatusOk();
        assertThat(bodyOf(result)).contains("\"balance\":" + expected);
    }

    private static void assertErrorCode(MvcTestResult result, int status, String errorCode) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo(errorCode);
    }
}
