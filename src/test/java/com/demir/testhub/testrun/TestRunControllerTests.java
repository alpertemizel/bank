package com.demir.testhub.testrun;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test motorunun uçtan uca testi: test case kaydet → çalıştır → doğrulama ve değişken sonuçlarına bak.
 * Hedef API yerine 127.0.0.1'de JDK'nın küçük HTTP sunucusu (ExplorerControllerTests ile aynı yöntem).
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TestRunControllerTests {

    private static final String TOKEN = "tok-abcdefghij-123456";

    private static HttpServer server;
    private static final AtomicReference<String> receivedPath = new AtomicReference<>();
    private static final AtomicReference<String> receivedAuthorization = new AtomicReference<>();
    private static final AtomicReference<String> receivedTrace = new AtomicReference<>();

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;

    private Project payHub;
    private Environment dev;

    @Autowired
    TestRunControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                           EnvironmentRepository environmentRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        // Sahte ödeme servisi: /payments/{id}
        server.createContext("/payments/", exchange -> {
            receivedPath.set(exchange.getRequestURI().getRawPath());
            receivedTrace.set(exchange.getRequestHeaders().getFirst("X-Trace-Id"));
            exchange.getResponseHeaders().add("X-Request-Id", "req-42");
            respond(exchange, 200, "application/json", """
                    {"id": "PAY-1", "status": "COMPLETED", "amount": 10.50, "accountNo": "00123",
                     "items": [{"sku": "A"}], "note": null}
                    """);
        });
        // Sahte kimlik servisi: token döner.
        server.createContext("/auth/token", exchange ->
                respond(exchange, 200, "application/json", "{\"access_token\": \"" + TOKEN + "\", \"expires_in\": 3600}"));
        // Gelen Authorization başlığını gövdede geri yansıtır ("echo").
        // Sahte bakiye servisi: kuruşlu ve double'ın tam tutamayacağı tutarlar.
        server.createContext("/balance", exchange ->
                respond(exchange, 200, "application/json", """
                        {"balance": 50000.00, "big": 12345678901234567.89, "fee": 0.1, "total": 0.3,
                         "huge": 1e999999999}
                        """));
        server.createContext("/echo", exchange -> {
            receivedAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 200, "text/plain", "authorization=" + receivedAuthorization.get());
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    private static void respond(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @BeforeEach
    void setUp() {
        projectRepository.deleteAll();
        receivedPath.set(null);
        receivedAuthorization.set(null);
        receivedTrace.set(null);
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @Test
    void passingTestEvaluatesAllAssertionTypesAndExtractsVariable() {
        long id = createTest("""
                {"name": "Ödeme sorgula", "method": "GET", "path": "/payments/PAY-1",
                 "assertions": [
                   {"type": "STATUS", "operator": "EQUALS", "expected": "200"},
                   {"type": "RESPONSE_TIME", "operator": "LESS_THAN", "expected": "5000"},
                   {"type": "HEADER", "target": "x-request-id", "operator": "EQUALS", "expected": "req-42"},
                   {"type": "JSON_PATH", "target": "$.status", "operator": "EQUALS", "expected": "COMPLETED"},
                   {"type": "JSON_PATH", "target": "$.amount", "operator": "EQUALS", "expected": "10.5"},
                   {"type": "JSON_PATH", "target": "$.amount", "operator": "GREATER_THAN", "expected": "10"},
                   {"type": "JSON_PATH", "target": "$.items[0].sku", "operator": "EQUALS", "expected": "A"},
                   {"type": "JSON_PATH", "target": "$.note", "operator": "EXISTS"},
                   {"type": "JSON_PATH", "target": "$.error", "operator": "NOT_EXISTS"},
                   {"type": "JSON_PATH", "target": "$.id", "operator": "MATCHES", "expected": "^PAY-\\\\d+$"},
                   {"type": "BODY", "operator": "CONTAINS", "expected": "COMPLETED"}
                 ],
                 "extractions": [
                   {"variable": "paymentId", "source": "JSON_PATH", "expression": "$.id"},
                   {"variable": "requestId", "source": "HEADER", "expression": "X-Request-Id"}
                 ]}
                """);

        MvcTestResult result = run(id, dev.getId(), "{}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.error").isNull();
        assertThat(result).bodyJson().extractingPath("$.assertions[?(@.passed == false)]").asArray().isEmpty();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.exchange.status").isEqualTo(200);
        // Yanıtta nasıl yazıldıysa öyle (BigDecimal): 10.50, double'daki gibi 10.5 değil.
        assertThat(result).bodyJson().extractingPath("$.assertions[4].actual").isEqualTo("10.50");
        assertThat(result).bodyJson().extractingPath("$.extractions[0].value").isEqualTo("PAY-1");
        assertThat(result).bodyJson().extractingPath("$.extractions[1].value").isEqualTo("req-42");
    }

    @Test
    void failingAssertionsReportActualValueAndReason() {
        long id = createTest("""
                {"name": "Hatalı beklentiler", "method": "GET", "path": "/payments/PAY-1",
                 "assertions": [
                   {"type": "STATUS", "operator": "EQUALS", "expected": "201"},
                   {"type": "JSON_PATH", "target": "$.missing", "operator": "EXISTS"},
                   {"type": "JSON_PATH", "target": "$.accountNo", "operator": "EQUALS", "expected": "123"},
                   {"type": "JSON_PATH", "target": "$.status", "operator": "LESS_THAN", "expected": "5"}
                 ],
                 "extractions": [{"variable": "x", "source": "JSON_PATH", "expression": "$.nope"}]}
                """);

        MvcTestResult result = run(id, dev.getId(), "{}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.assertions[0].passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.assertions[0].actual").isEqualTo("200");
        assertThat(result).bodyJson().extractingPath("$.assertions[1].message").isEqualTo("Bulunamadı");
        // "00123" bir kimlik; sayı gibi 123'e eşit sayılmamalı.
        assertThat(result).bodyJson().extractingPath("$.assertions[2].passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.assertions[3].message").isEqualTo("Gerçek değer sayı değil");
        assertThat(result).bodyJson().extractingPath("$.extractions[0].passed").isEqualTo(false);
    }

    // Faz 5b-2: JSON'daki ondalıklar double'a değil BigDecimal'e okunur; kuruş ve basamak kaybolmaz.
    @Test
    void moneyIsReadExactlyAsWrittenInTheResponse() {
        long id = createTest("""
                {"name": "Bakiye", "method": "GET", "path": "/balance",
                 "assertions": [
                   {"type": "JSON_PATH", "target": "$.big", "operator": "EQUALS", "expected": "12345678901234567.89"},
                   {"type": "JSON_PATH", "target": "$.total", "operator": "EQUALS",
                    "expected": "{{fee}} + 0.2", "formula": true}
                 ],
                 "extractions": [
                   {"variable": "bakiye", "source": "JSON_PATH", "expression": "$.balance"},
                   {"variable": "fee", "source": "JSON_PATH", "expression": "$.fee"},
                   {"variable": "huge", "source": "JSON_PATH", "expression": "$.huge"}
                 ]}
                """);

        MvcTestResult result = run(id, dev.getId(), "{}");

        assertThat(result).hasStatusOk();
        // double'la 12345678901234567.89 → 1.2345678901234568E16 olurdu, eşitlik tutmazdı.
        assertThat(result).bodyJson().extractingPath("$.assertions[0].passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.assertions[0].actual").isEqualTo("12345678901234567.89");
        // Çekilen değer formülde kullanılır: 0.1 + 0.2 = 0.3 (double'da 0.30000000000000004).
        assertThat(result).bodyJson().extractingPath("$.assertions[1].passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.extractions[0].value").isEqualTo("50000.00");
        // Çok büyük üs düz yazılmaz (milyarlarca sıfır olurdu); bilimsel yazımla kalır.
        assertThat(result).bodyJson().extractingPath("$.extractions[2].value").isEqualTo("1E+999999999");
    }

    @Test
    void optionalExtractionDoesNotFailTheTestWhenTheValueIsMissing() {
        MvcTestResult saved = save("""
                {"name": "İsteğe bağlı", "method": "GET", "path": "/payments/PAY-1",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}],
                 "extractions": [
                   {"variable": "paymentId", "source": "JSON_PATH", "expression": "$.id", "optional": false},
                   {"variable": "errorCode", "source": "JSON_PATH", "expression": "$.errorCode", "optional": true},
                   {"variable": "retryAfter", "source": "HEADER", "expression": "Retry-After", "optional": true}
                 ]}
                """);
        assertThat(saved).hasStatus(HttpStatus.CREATED);
        // Kapalıyken alan hiç yazılmaz: bu özellikten önce kaydedilmiş testlerin JSON'u aynı kalır.
        assertThat(saved).bodyJson().extractingPath("$.extractions[0]").asMap().doesNotContainKey("optional");
        assertThat(saved).bodyJson().extractingPath("$.extractions[1].optional").isEqualTo(true);
        long id = Long.parseLong(saved.getResponse().getHeader("Location").replaceAll(".*/", ""));

        MvcTestResult result = run(id, dev.getId(), "{}");

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.extractions[0].value").isEqualTo("PAY-1");
        assertThat(result).bodyJson().extractingPath("$.extractions[1].passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.extractions[1].value").isNull();
        assertThat(result).bodyJson().extractingPath("$.extractions[1].message")
                .isEqualTo("Yanıtta bulunamadı (isteğe bağlı, değişken boş kaldı)");
        assertThat(result).bodyJson().extractingPath("$.extractions[2].passed").isEqualTo(true);
    }

    @Test
    void variablesAreFilledFromRunRequestAndBuiltIns() {
        long id = createTest("""
                {"name": "Değişkenli", "method": "GET", "path": "/payments/{paymentId}",
                 "pathParams": {"paymentId": "{{paymentId}}"},
                 "headers": [{"name": "X-Trace-Id", "value": "trace-{{$uuid}}"}],
                 "assertions": [{"type": "JSON_PATH", "target": "$.id", "operator": "EQUALS", "expected": "{{paymentId}}"}]}
                """);

        MvcTestResult result = run(id, dev.getId(), "{\"paymentId\": \"PAY-1\"}");

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(receivedPath.get()).isEqualTo("/payments/PAY-1");
        assertThat(receivedTrace.get()).matches("trace-[0-9a-f-]{36}");
    }

    // Beklenen değer formülle hesaplanır (Faz 3): "ödeme sonrası bakiye = önceki − tutar − masraf" gibi.
    @Test
    void formulaComputesTheExpectedValueBeforeComparing() {
        MvcTestResult saved = save("""
                {"name": "Formül", "method": "GET", "path": "/payments/PAY-1",
                 "assertions": [
                   {"type": "JSON_PATH", "target": "$.amount", "operator": "EQUALS",
                    "expected": "{{toplam}} - {{masraf}}", "formula": true},
                   {"type": "JSON_PATH", "target": "$.amount", "operator": "LESS_THAN",
                    "expected": "round({{toplam}} / 3, 2)", "formula": true},
                   {"type": "JSON_PATH", "target": "$.amount", "operator": "EQUALS",
                    "expected": "{{masraf}} / 0", "formula": true},
                   {"type": "STATUS", "operator": "EQUALS", "expected": "200"}
                 ]}
                """);
        assertThat(saved).hasStatus(HttpStatus.CREATED);
        assertThat(saved).bodyJson().extractingPath("$.assertions[0].formula").isEqualTo(true);
        assertThat(saved).bodyJson().extractingPath("$.assertions[3].formula").isEqualTo(false);
        long id = Long.parseLong(saved.getResponse().getHeader("Location").replaceAll(".*/", ""));

        MvcTestResult result = run(id, dev.getId(), "{\"toplam\": \"11\", \"masraf\": \"0.50\"}");

        // 11 - 0.50 = 10.50; yanıttaki 10.5 ile sayı olarak eşit.
        assertThat(result).bodyJson().extractingPath("$.assertions[0].passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.assertions[0].expected").isEqualTo("10.50");
        assertThat(result).bodyJson().extractingPath("$.assertions[0].calculation").isEqualTo("11 - 0.50");
        // round(11 / 3, 2) = 3.67; 10.5 bundan küçük değil.
        assertThat(result).bodyJson().extractingPath("$.assertions[1].passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.assertions[1].expected").isEqualTo("3.67");
        assertThat(result).bodyJson().extractingPath("$.assertions[1].message").isEqualTo("Küçük değil");
        // Hesaplanamayan formül testi durdurmaz, o doğrulama başarısız olur.
        assertThat(result).bodyJson().extractingPath("$.assertions[2].passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.assertions[2].expected").isNull();
        assertThat(result).bodyJson().extractingPath("$.assertions[2].message").isEqualTo("Formül hesaplanamadı: Sıfıra bölme");
        assertThat(result).bodyJson().extractingPath("$.assertions[3].passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.assertions[3].calculation").isNull();
    }

    @Test
    void formulaWithASecretShowsItMasked() throws Exception {
        long id = createTest("""
                {"name": "Formülde sır", "method": "GET", "path": "/payments/PAY-1",
                 "assertions": [{"type": "JSON_PATH", "target": "$.amount", "operator": "EQUALS",
                                 "expected": "{{accessToken}} + 1", "formula": true}]}
                """);

        MvcTestResult result = run(id, dev.getId(), "{\"accessToken\": \"" + TOKEN + "\"}");

        assertThat(result).bodyJson().extractingPath("$.assertions[0].calculation").isEqualTo("**** + 1");
        assertThat(result).bodyJson().extractingPath("$.assertions[0].message").asString().contains("****");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain(TOKEN);
    }

    @Test
    void invalidFormulasAreRejectedOnSave() {
        MvcTestResult syntax = save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "assertions": [{"type": "JSON_PATH", "target": "$.a", "operator": "EQUALS",
                                 "expected": "{{bakiye}} = 5", "formula": true}]}
                """);
        assertThat(syntax).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(syntax).bodyJson().extractingPath("$.detail").asString()
                .isEqualTo("Formül hatası: 12. karakterde: eşitlik için == yazın");
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "assertions": [{"type": "JSON_PATH", "target": "$.a", "operator": "CONTAINS",
                                 "expected": "{{a}} + 1", "formula": true}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "assertions": [{"type": "JSON_PATH", "target": "$.a", "operator": "EQUALS",
                                 "expected": "{{foo.bar}} + 1", "formula": true}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // Yazarken canlı denetim: kaydetmeden, hesaplamadan yalnızca yazım. Hata da 200 ile döner.
    @Test
    void formulaCheckReportsSyntaxErrorsWithTheirPosition() {
        MvcTestResult valid = checkFormula("{\"formula\": \"{{data.tip}} == 'EFT' && {{tanimsiz}} > 0\"}");
        assertThat(valid).hasStatusOk();
        assertThat(valid).bodyJson().extractingPath("$.valid").isEqualTo(true);
        assertThat(valid).bodyJson().extractingPath("$.message").isNull();

        MvcTestResult invalid = checkFormula("{\"formula\": \"{{bakiye}} = 5\"}");
        assertThat(invalid).hasStatusOk();
        assertThat(invalid).bodyJson().extractingPath("$.valid").isEqualTo(false);
        assertThat(invalid).bodyJson().extractingPath("$.message").isEqualTo("12. karakterde: eşitlik için == yazın");
        // Konum 0'dan sayılır (mesajdaki "12." 1'den).
        assertThat(invalid).bodyJson().extractingPath("$.position").isEqualTo(11);

        MvcTestResult empty = checkFormula("{}");
        assertThat(empty).bodyJson().extractingPath("$.message").isEqualTo("Formül boş");
        assertThat(empty).bodyJson().extractingPath("$.position").isNull();
    }

    private MvcTestResult checkFormula(String json) {
        return mvc.post().uri("/api/expressions/check").contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    @Test
    void undefinedVariableFailsWithoutSendingRequest() {
        long id = createTest("""
                {"name": "Eksik değişken", "method": "GET", "path": "/payments/{paymentId}",
                 "pathParams": {"paymentId": "{{paymentId}}"}}
                """);

        MvcTestResult result = run(id, dev.getId(), "{}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.error").asString().contains("paymentId");
        assertThat(result).bodyJson().extractingPath("$.exchange").isNull();
        assertThat(receivedPath.get()).isNull();
    }

    // Token adı taşıyan değişkenler ekranda hiç görünmemeli: ne çekilen değerde ne yanıt gövdesinde.
    @Test
    void extractedTokenIsMaskedEverywhere() throws Exception {
        long id = createTest("""
                {"name": "Token al", "method": "POST", "path": "/auth/token", "body": "{}",
                 "assertions": [{"type": "JSON_PATH", "target": "$.access_token", "operator": "EXISTS"}],
                 "extractions": [{"variable": "accessToken", "source": "JSON_PATH", "expression": "$.access_token"}]}
                """);

        MvcTestResult result = run(id, dev.getId(), "{}");

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.extractions[0].value").isEqualTo("****");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain(TOKEN);
    }

    // Değeri yalnızca değişken olan Authorization başlığı kaydedilebilir; token çalıştırırken gelir ve maskelenir.
    @Test
    void authorizationHeaderWithVariableIsSentAndMasked() throws Exception {
        long id = createTest("""
                {"name": "Yetkili istek", "method": "GET", "path": "/echo",
                 "headers": [{"name": "Authorization", "value": "Bearer {{accessToken}}"}]}
                """);

        MvcTestResult result = run(id, dev.getId(), "{\"accessToken\": \"" + TOKEN + "\"}");

        assertThat(receivedAuthorization.get()).isEqualTo("Bearer " + TOKEN);
        assertThat(result).bodyJson().extractingPath("$.exchange.body").isEqualTo("authorization=Bearer ****");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain(TOKEN);
    }

    @Test
    void unreachableOrForbiddenTargetIsAFailedResultNotAnHttpError() {
        Environment external = environmentRepository.save(new Environment(payHub, "UAT", "http://example.com"));
        long id = createTest("""
                {"name": "İzinsiz", "method": "GET", "path": "/x"}
                """);

        MvcTestResult result = run(id, external.getId(), "{}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.error").isNotNull();
    }

    @Test
    void invalidAssertionsAreRejectedOnSave() {
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "assertions": [{"type": "STATUS", "operator": "CONTAINS", "expected": "20"}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "assertions": [{"type": "JSON_PATH", "target": "$.[[", "operator": "EXISTS"}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS"}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "assertions": [{"type": "BODY", "operator": "MATCHES", "expected": "(["}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "assertions": [{"type": "UNKNOWN", "operator": "EQUALS", "expected": "1"}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "extractions": [{"variable": "a", "source": "JSON_PATH", "expression": "$.a"},
                                 {"variable": "a", "source": "HEADER", "expression": "X-A"}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "extractions": [{"variable": "1bad", "source": "JSON_PATH", "expression": "$.a"}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        // Sabit token içeren Authorization hâlâ reddedilir.
        assertThat(save("""
                {"name": "T", "method": "GET", "path": "/x",
                 "headers": [{"name": "Authorization", "value": "Bearer abc{{x}}"}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void environmentOfAnotherProjectIsNotFound() {
        long id = createTest("""
                {"name": "T", "method": "GET", "path": "/payments/PAY-1"}
                """);
        Project titan = projectRepository.save(new Project("Titan", null));
        Environment titanDev = environmentRepository.save(new Environment(titan, "DEV", "http://127.0.0.1:1"));

        assertThat(run(id, titanDev.getId(), "{}")).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.post().uri("/api/projects/{p}/test-cases/{id}/run", payHub.getId(), id)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    private MvcTestResult save(String json) {
        return mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    private long createTest(String json) {
        MvcTestResult result = save(json);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }

    private MvcTestResult run(long testCaseId, long environmentId, String variablesJson) {
        return mvc.post().uri("/api/projects/{p}/test-cases/{id}/run", payHub.getId(), testCaseId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + environmentId + ", \"variables\": " + variablesJson + "}")
                .exchange();
    }
}
