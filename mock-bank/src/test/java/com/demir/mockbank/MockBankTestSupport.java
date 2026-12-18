package com.demir.mockbank;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mock banka testlerinin ortak temeli.
 *
 * Tüm test sınıfları aynı Spring bağlamını (context) paylaşır; durum bellekte olduğu için her testten
 * önce POST /admin/reset ile başlangıca dönülür ve saat sabit bir ana alınır.
 */
@SpringBootTest(properties = "mockbank.slow-delay=200ms")
@AutoConfigureMockMvc
@Import(MockBankTestSupport.TestClockConfig.class)
public abstract class MockBankTestSupport {

    protected static final Instant START = Instant.parse("2026-12-18T09:00:00Z");

    /** Uygulamanın Clock bean'i yerine elle ilerletilen saat. @Primary: iki Clock varken bu seçilir. */
    @TestConfiguration
    static class TestClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }
    }

    protected final MockMvcTester mvc;
    protected final MutableClock clock;

    protected MockBankTestSupport(MockMvcTester mvc, MutableClock clock) {
        this.mvc = mvc;
        this.clock = clock;
    }

    @BeforeEach
    void resetMockBank() {
        clock.set(START);
        assertThat(mvc.post().uri("/admin/reset").exchange()).hasStatusOk();
    }

    /** application.yml'daki demo kimliğiyle token alır. */
    protected String token() {
        MvcTestResult result = mvc.post().uri("/oauth/token")
                .header(HttpHeaders.AUTHORIZATION, basic("testhub", "testhub-secret"))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("grant_type=client_credentials")
                .exchange();
        assertThat(result).hasStatusOk();
        return parseString(result, "access_token");
    }

    protected MvcTestResult get(String path, String token) {
        return mvc.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
    }

    protected MvcTestResult postJson(String path, String token, String json) {
        return mvc.post().uri(path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    protected MvcTestResult post(String path, String token) {
        return mvc.post().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
    }

    /** ACC-1001 (KGS) → ACC-2001 (KGS) transferi oluşturur ve transactionId'yi döner. */
    protected String createTransfer(String token, String amount) {
        MvcTestResult result = postJson("/api/transfers", token, transferJson("ACC-1001", "ACC-2001", amount, "KGS"));
        assertThat(result).hasStatus(201);
        return parseString(result, "transactionId");
    }

    protected static String transferJson(String source, String target, String amount, String currency) {
        return """
                {"sourceAccountId": "%s", "targetAccountId": "%s", "amount": %s, "currency": "%s"}
                """.formatted(source, target, amount, currency);
    }

    protected static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    /** Yanıt gövdesinden üst düzey bir metin alanını okur. */
    protected static String parseString(MvcTestResult result, String field) {
        Object value = JsonPath.read(bodyOf(result), "$." + field);
        return String.valueOf(value);
    }

    protected static String bodyOf(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
