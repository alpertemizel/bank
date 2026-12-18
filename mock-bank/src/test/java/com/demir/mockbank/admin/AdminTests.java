package com.demir.mockbank.admin;

import com.demir.mockbank.MockBankTestSupport;
import com.demir.mockbank.MutableClock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

/** /admin uç noktaları, FLAKY ve SLOW modları ve /openapi.json. */
class AdminTests extends MockBankTestSupport {

    @Autowired
    AdminTests(MockMvcTester mvc, MutableClock clock) {
        super(mvc, clock);
    }

    @Test
    void modeCanBeReadAndChangedCaseInsensitively() {
        assertThat(mvc.get().uri("/admin/mode").exchange()).bodyJson()
                .extractingPath("$.mode").isEqualTo("NORMAL");

        MvcTestResult changed = setMode("{\"mode\": \"slow\", \"delayMs\": 1500}");
        assertThat(changed).hasStatusOk();
        assertThat(changed).bodyJson().extractingPath("$.mode").isEqualTo("SLOW");
        assertThat(changed).bodyJson().extractingPath("$.slowDelayMs").asNumber().isEqualTo(1500);
        assertThat(changed).bodyJson().extractingPath("$.description").asString().isNotBlank();

        MvcTestResult reset = mvc.post().uri("/admin/reset").exchange();
        assertThat(reset).bodyJson().extractingPath("$.mode").isEqualTo("NORMAL");
        // Sıfırlama gecikmeyi de varsayılana döndürür (testlerde 200 ms).
        assertThat(mvc.get().uri("/admin/mode").exchange()).bodyJson()
                .extractingPath("$.slowDelayMs").asNumber().isEqualTo(200);
    }

    @Test
    void invalidModeOrDelayIs400() {
        MvcTestResult mode = setMode("{\"mode\": \"KAPALI\"}");
        assertThat(mode).hasStatus(400);
        assertThat(mode).bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_MODE");

        MvcTestResult delay = setMode("{\"mode\": \"SLOW\", \"delayMs\": 600000}");
        assertThat(delay).hasStatus(400);
        assertThat(delay).bodyJson().extractingPath("$.errorCode").isEqualTo("INVALID_DELAY");
    }

    @Test
    void flakyModeFailsEveryOtherGetWithRetryAfter() {
        String token = token();
        setMode("{\"mode\": \"FLAKY\"}");

        MvcTestResult first = get("/api/accounts", token);
        assertThat(first).hasStatus(503);
        assertThat(first).headers().hasValue(HttpHeaders.RETRY_AFTER, "1");
        assertThat(first).bodyJson().extractingPath("$.errorCode").isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(get("/api/accounts", token)).hasStatusOk();
        assertThat(get("/api/accounts", token)).hasStatus(503);
        assertThat(get("/api/accounts", token)).hasStatusOk();

        // POST etkilenmez.
        assertThat(postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-2001", "10", "KGS"))).hasStatus(201);
    }

    @Test
    void flakyCounterIsNotAdvancedByUnauthenticatedRequests() {
        String token = token();
        setMode("{\"mode\": \"FLAKY\"}");

        assertThat(mvc.get().uri("/api/accounts").exchange()).hasStatus(401);
        assertThat(get("/api/accounts", token)).hasStatus(503); // hâlâ "ilk" istek
    }

    @Test
    void slowModeDelaysTheResponseAfterTheTransferIsCreated() {
        String token = token();
        setMode("{\"mode\": \"SLOW\", \"delayMs\": 300}");

        long started = System.nanoTime();
        MvcTestResult created = postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-2001", "100", "KGS"));
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        assertThat(created).hasStatus(201);
        assertThat(elapsedMs).isGreaterThanOrEqualTo(300);

        // GET'ler gecikmez; transfer gerçekten oluşmuş.
        String id = parseString(created, "transactionId");
        long getStarted = System.nanoTime();
        assertThat(get("/api/transfers/" + id, token)).hasStatusOk();
        assertThat((System.nanoTime() - getStarted) / 1_000_000).isLessThan(300);
    }

    @Test
    void openApiDocumentIsServedWithoutToken() {
        MvcTestResult result = mvc.get().uri("/openapi.json").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_JSON);
        assertThat(result).bodyJson().extractingPath("$.info.title").isEqualTo("Demir Mock Bank API");
        assertThat(result).bodyJson().extractingPath("$.paths").asMap().containsOnlyKeys(
                "/oauth/token",
                "/api/accounts", "/api/accounts/{accountId}", "/api/accounts/{accountId}/balance",
                "/api/transfers", "/api/transfers/{transactionId}",
                "/api/transfers/{transactionId}/confirm", "/api/transfers/{transactionId}/cancel",
                "/admin/reset", "/admin/mode");
    }

    private MvcTestResult setMode(String json) {
        return mvc.put().uri("/admin/mode").contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }
}
