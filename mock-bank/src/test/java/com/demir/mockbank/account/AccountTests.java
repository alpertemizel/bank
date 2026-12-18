package com.demir.mockbank.account;

import com.demir.mockbank.MockBankTestSupport;
import com.demir.mockbank.MutableClock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

/** /api/accounts uç noktaları ve V2 (sözleşme değişikliği) modu. */
class AccountTests extends MockBankTestSupport {

    @Autowired
    AccountTests(MockMvcTester mvc, MutableClock clock) {
        super(mvc, clock);
    }

    @Test
    void accountsAreListedInAFixedOrderWithoutBalances() {
        MvcTestResult result = get("/api/accounts", token());

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.accounts[*].id").asArray()
                .containsExactly("ACC-1001", "ACC-1002", "ACC-2001");
        assertThat(result).bodyJson().extractingPath("$.accounts[0].accountNumber").isEqualTo("9990001001");
        assertThat(result).bodyJson().extractingPath("$.accounts[0].currency").isEqualTo("KGS");
        assertThat(result).bodyJson().extractingPath("$.accounts[0].status").isEqualTo("ACTIVE");
        assertThat(bodyOf(result)).doesNotContain("balance");
    }

    @Test
    void accountDetailAndBalance() {
        String token = token();

        MvcTestResult detail = get("/api/accounts/ACC-1002", token);
        assertThat(detail).hasStatusOk();
        assertThat(detail).bodyJson().extractingPath("$.currency").isEqualTo("USD");

        MvcTestResult balance = get("/api/accounts/ACC-1001/balance", token);
        assertThat(balance).hasStatusOk();
        assertThat(balance).bodyJson().extractingPath("$.accountId").isEqualTo("ACC-1001");
        assertThat(balance).bodyJson().extractingPath("$.currency").isEqualTo("KGS");
        // JSON'da sayı olarak ve iki ondalık haneyle: 50000.00
        assertThat(bodyOf(balance)).contains("\"balance\":50000.00");
    }

    @Test
    void unknownAccountIs404() {
        MvcTestResult result = get("/api/accounts/ACC-9999/balance", token());

        assertThat(result).hasStatus(404);
        assertThat(result).bodyJson().extractingPath("$.errorCode").isEqualTo("ACCOUNT_NOT_FOUND");
    }

    @Test
    void v2ModeChangesTheAccountContract() {
        String token = token();
        setMode("{\"mode\": \"V2\"}");

        MvcTestResult list = get("/api/accounts", token);
        assertThat(list).hasStatusOk();
        assertThat(list).bodyJson().extractingPath("$.accounts[0].number").isEqualTo("9990001001");
        assertThat(list).bodyJson().extractingPath("$.accounts[0].currency.code").isEqualTo("KGS");
        assertThat(bodyOf(list)).doesNotContain("accountNumber");

        MvcTestResult detail = get("/api/accounts/ACC-1001", token);
        assertThat(detail).bodyJson().extractingPath("$.currency.code").isEqualTo("KGS");

        // Bakiye yanıtı V2'den etkilenmez (transfer senaryosu çalışmaya devam eder).
        assertThat(get("/api/accounts/ACC-1001/balance", token)).bodyJson()
                .extractingPath("$.currency").isEqualTo("KGS");
    }

    private void setMode(String json) {
        assertThat(mvc.put().uri("/admin/mode").contentType(MediaType.APPLICATION_JSON).content(json).exchange())
                .hasStatusOk();
    }
}
