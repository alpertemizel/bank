package com.demir.testhub.scenario;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.dataset.DatasetRepository;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Faz 3b adım türleri uçtan uca: koşullu adım, bekleme (DELAY), değişken atama (SET_VARIABLE) ve her test
 * adımının otomatik çıktısı {{steps.x.httpStatus}}. Hedef 127.0.0.1'de küçük bir sahte servis
 * (ScenarioControllerTests ile aynı yöntem ve aynı ayarlar: Spring aynı uygulama bağlamını yeniden kullanır).
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ScenarioStepTypesTests {

    private static final String TOKEN = "tok-steptypes-0123456789";

    private static HttpServer server;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final ScenarioRepository scenarioRepository;
    private final DatasetRepository datasetRepository;

    private Project bank;
    private Environment dev;

    @Autowired
    ScenarioStepTypesTests(MockMvcTester mvc, ProjectRepository projectRepository,
                           EnvironmentRepository environmentRepository, ScenarioRepository scenarioRepository,
                           DatasetRepository datasetRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.scenarioRepository = scenarioRepository;
        this.datasetRepository = datasetRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/auth/token", exchange ->
                respond(exchange, 200, "{\"access_token\": \"" + TOKEN + "\"}"));
        // POST /payments → 201 yeni ödeme; GET /payments/{id} → 200, numarayı geri yollar.
        server.createContext("/payments", exchange -> {
            if (exchange.getRequestMethod().equals("POST")) {
                respond(exchange, 201, "{\"id\": \"PAY-9\", \"balance\": 1000.00}");
            } else {
                String id = exchange.getRequestURI().getPath().replace("/payments/", "");
                respond(exchange, 200, "{\"id\": \"" + id + "\"}");
            }
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @BeforeEach
    void setUp() {
        scenarioRepository.deleteAll();
        datasetRepository.deleteAll();
        projectRepository.deleteAll();
        bank = projectRepository.save(new Project("Bank", null));
        dev = environmentRepository.save(new Environment(bank, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    // "EFT ise ödeme yap": koşul yanlışsa adım atlanır ama senaryo KALMAZ. Veri setinin her satırı ayrı karar verir.
    @Test
    void falseConditionSkipsTheStepButTheScenarioStillPasses() {
        long datasetId = createDataset("Kanallar", "[\"tip\"]", "[{\"tip\": \"EFT\"}, {\"tip\": \"FAST\"}]");
        long login = login();
        long pay = createPayment();
        long scenarioId = createScenario("""
                {"name": "Koşullu ödeme", "datasetId": %d, "steps": [
                  {"testCaseId": %d, "key": "login"},
                  {"testCaseId": %d, "key": "pay", "condition": "{{data.tip}} == 'EFT'"}]}
                """.formatted(datasetId, login, pay));

        MvcTestResult scenario = mvc.get().uri("/api/scenarios/{id}", scenarioId).exchange();
        assertThat(scenario).bodyJson().extractingPath("$.steps[1].condition").isEqualTo("{{data.tip}} == 'EFT'");
        // Koşulda kullanılan sütun da senaryonun istediği sütunlardan.
        assertThat(scenario).bodyJson().extractingPath("$.dataColumns[0]").isEqualTo("tip");

        MvcTestResult result = run(scenarioId);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.passedIterations").isEqualTo(2);
        // 1. satır EFT: ödeme adımı çalıştı.
        assertThat(result).bodyJson().extractingPath("$.iterations[0].steps[1].status").isEqualTo("PASSED");
        assertThat(result).bodyJson().extractingPath("$.iterations[0].steps[1].condition")
                .isEqualTo("{{data.tip}} == 'EFT' → EFT == 'EFT'");
        // 2. satır FAST: ödeme adımı atlandı (istek gönderilmedi), iterasyon yine geçti.
        assertThat(result).bodyJson().extractingPath("$.iterations[1].status").isEqualTo("PASSED");
        assertThat(result).bodyJson().extractingPath("$.iterations[1].passedSteps").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.iterations[1].steps[1].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.iterations[1].steps[1].result").isNull();
        assertThat(result).bodyJson().extractingPath("$.iterations[1].steps[1].message")
                .isEqualTo("Koşul sağlanmadı; adım çalıştırılmadı.");
        assertThat(result).bodyJson().extractingPath("$.iterations[1].steps[1].condition")
                .isEqualTo("{{data.tip}} == 'EFT' → FAST == 'EFT'");
    }

    // httpStatus her test adımının çıktısı; atama adımı formüllerle yeni değer üretir, sonraki atama öncekini
    // {{ad}} ile, sonraki adım {{steps.hesapla.ad}} ile kullanır. Adımın kendi doğrulaması da kendi çıktısını görür.
    @Test
    void assignmentsUseHttpStatusAndEarlierAssignments() {
        long login = login();
        long pay = createPayment();
        long check = createTest("""
                {"name": "Hesaplananla sorgula", "method": "GET", "path": "/payments/{id}",
                 "pathParams": {"id": "{{steps.hesapla.ikiKat}}"},
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "{{steps.check.httpStatus}}",
                                 "formula": true},
                                {"type": "JSON_PATH", "target": "$.id", "operator": "EQUALS",
                                 "expected": "{{ikiKat}}", "formula": true}]}
                """);
        long scenarioId = createScenario("""
                {"name": "Atamalar", "steps": [
                  {"testCaseId": %d, "key": "login"},
                  {"testCaseId": %d, "key": "pay"},
                  {"type": "SET_VARIABLE", "key": "hesapla", "name": "Hesapla", "assignments": [
                    {"name": "durum", "formula": "{{steps.pay.httpStatus}}"},
                    {"name": "ikiKat", "formula": "{{durum}} * 2"},
                    {"name": "kalan", "formula": "{{steps.pay.bakiye}} - round(10 / 3, 2)"}]},
                  {"testCaseId": %d, "key": "check"}]}
                """.formatted(login, pay, check));

        MvcTestResult scenario = mvc.get().uri("/api/scenarios/{id}", scenarioId).exchange();
        assertThat(scenario).bodyJson().extractingPath("$.steps[1].outputs").asArray()
                .containsExactly("httpStatus", "paymentId", "bakiye");
        assertThat(scenario).bodyJson().extractingPath("$.steps[2].type").isEqualTo("SET_VARIABLE");
        assertThat(scenario).bodyJson().extractingPath("$.steps[2].displayName").isEqualTo("Hesapla");
        assertThat(scenario).bodyJson().extractingPath("$.steps[2].outputs").asArray()
                .containsExactly("durum", "ikiKat", "kalan");
        // Senaryonun dışarıdan istediği değişken yok: hepsi önceki adımlarda üretiliyor.
        assertThat(scenario).bodyJson().extractingPath("$.inputVariables").asArray().isEmpty();

        MvcTestResult result = run(scenarioId);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[2].name").isEqualTo("Hesapla");
        assertThat(result).bodyJson().extractingPath("$.steps[2].variables[0].value").isEqualTo("201");
        assertThat(result).bodyJson().extractingPath("$.steps[2].variables[1].calculation").isEqualTo("201 * 2");
        assertThat(result).bodyJson().extractingPath("$.steps[2].variables[1].value").isEqualTo("402");
        // Tam ondalık: 1000.00 - 3.33 = 996.67 (double olsaydı 996.6700000000001 olabilirdi).
        assertThat(result).bodyJson().extractingPath("$.steps[2].variables[2].value").isEqualTo("996.67");
        assertThat(result).bodyJson().extractingPath("$.steps[3].result.exchange.url").asString().endsWith("/payments/402");
        assertThat(result).bodyJson().extractingPath("$.steps[3].result.assertions[0].passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[3].result.assertions[0].calculation").isEqualTo("200");
    }

    @Test
    void delayStepWaits() {
        long scenarioId = createScenario("""
                {"name": "Bekleyen", "steps": [
                  {"testCaseId": %d},
                  {"type": "DELAY", "delayMs": 50}]}
                """.formatted(login()));

        MvcTestResult result = run(scenarioId);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[1].type").isEqualTo("DELAY");
        // Anahtar verilmediği için türün adından üretildi.
        assertThat(result).bodyJson().extractingPath("$.steps[1].key").isEqualTo("bekle");
        assertThat(result).bodyJson().extractingPath("$.steps[1].name").isEqualTo("Bekle");
        assertThat(result).bodyJson().extractingPath("$.steps[1].testCaseId").isNull();
        assertThat(result).bodyJson().extractingPath("$.steps[1].message").isEqualTo("50 ms beklendi.");
        assertThat(result).bodyJson().extractingPath("$.steps[1].durationMs").asNumber().satisfies(
                ms -> assertThat(ms.longValue()).isGreaterThanOrEqualTo(50));
    }

    // Hesaplanamayan koşul ya da atama adımı KALDIRIR (sessizce "yanlış" sayılmaz) ve senaryoyu durdurur.
    @Test
    void conditionAndAssignmentErrorsFailTheStep() {
        long login = login();
        long divide = createScenario("""
                {"name": "Sıfıra bölen", "defaultVariables": {"sifir": "0"}, "steps": [
                  {"type": "SET_VARIABLE", "key": "hesapla", "assignments": [{"name": "x", "formula": "1 / {{sifir}}"}]},
                  {"testCaseId": %d}]}
                """.formatted(login));
        MvcTestResult divided = run(divide);
        assertThat(divided).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(divided).bodyJson().extractingPath("$.steps[0].status").isEqualTo("FAILED");
        assertThat(divided).bodyJson().extractingPath("$.steps[0].message")
                .isEqualTo("Formül hesaplanamadı: x: Sıfıra bölme");
        assertThat(divided).bodyJson().extractingPath("$.steps[0].variables[0].error").isEqualTo("Sıfıra bölme");
        assertThat(divided).bodyJson().extractingPath("$.steps[1].status").isEqualTo("SKIPPED");

        long notBoolean = createScenario("""
                {"name": "Sayı koşul", "defaultVariables": {"sayi": "1"}, "steps": [
                  {"testCaseId": %d, "condition": "{{sayi}} + 1"}]}
                """.formatted(login));
        MvcTestResult numeric = run(notBoolean);
        assertThat(numeric).bodyJson().extractingPath("$.steps[0].status").isEqualTo("FAILED");
        assertThat(numeric).bodyJson().extractingPath("$.steps[0].message").asString()
                .startsWith("Koşul hesaplanamadı: Koşul doğru ya da yanlış (true/false) sonuç vermeli; sonuç: 2.");
        assertThat(numeric).bodyJson().extractingPath("$.steps[0].result").isNull();
    }

    // Sırlar koşulun ve atamanın gösterilen hesabında da maskelenir.
    @Test
    void secretsAreMaskedInConditionsAndAssignments() throws Exception {
        long scenarioId = createScenario("""
                {"name": "Sırlı", "steps": [
                  {"testCaseId": %d, "key": "login"},
                  {"type": "SET_VARIABLE", "key": "kopya", "assignments": [
                    {"name": "ayniToken", "formula": "{{steps.login.accessToken}}"},
                    {"name": "dolu", "formula": "{{accessToken}} != ''"}],
                   "condition": "{{steps.login.accessToken}} != 'x'"}]}
                """.formatted(login()));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[1].condition").asString().contains("**** != 'x'");
        assertThat(result).bodyJson().extractingPath("$.steps[1].variables[0].value").isEqualTo("****");
        assertThat(result).bodyJson().extractingPath("$.steps[1].variables[1].value").isEqualTo("true");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain(TOKEN);
    }

    @Test
    void stepTypesAreValidatedOnSave() {
        long login = login();
        assertBadRequest(save("{\"name\": \"S\", \"steps\": [{\"type\": \"DELAY\", \"delayMs\": 100}]}"),
                "en az bir test (istek) adımı olmalı");
        assertBadRequest(saveSteps(login, "{\"type\": \"DELAY\", \"delayMs\": 60001}"),
                "2. adım: bekleme süresi 1 ile 60000 ms (60 sn) arasında olmalı");
        assertBadRequest(saveSteps(login, "{\"type\": \"DELAY\"}"), "bekleme süresi");
        assertBadRequest(saveSteps(login, "{\"type\": \"SET_VARIABLE\", \"assignments\": []}"),
                "2. adım: en az bir değişken atanmalı");
        assertBadRequest(saveSteps(login, "{\"type\": \"SET_VARIABLE\", \"assignments\": ["
                + "{\"name\": \"a\", \"formula\": \"1\"}, {\"name\": \"a\", \"formula\": \"2\"}]}"), "'a' iki kez atanmış");
        assertBadRequest(saveSteps(login, "{\"type\": \"SET_VARIABLE\", \"assignments\": ["
                + "{\"name\": \"1a\", \"formula\": \"1\"}]}"), "geçersiz değişken adı '1a'");
        assertBadRequest(saveSteps(login, "{\"type\": \"SET_VARIABLE\", \"assignments\": ["
                + "{\"name\": \"a\", \"formula\": \"1 +\"}]}"), "2. adım, a: 4. karakterde: formül eksik bitti");
        assertBadRequest(saveSteps(login, "{\"type\": \"REQUEST\"}"), "2. adım: test seçilmeli");
        // Koşulun yazımı kaydederken denetlenir.
        assertBadRequest(saveSteps(login, "{\"testCaseId\": " + login + ", \"key\": \"b\", \"condition\": \"{{x}} = 1\"}"),
                "2. adım, koşul: 7. karakterde: eşitlik için == yazın");
        // Koşul ve atamanın ortamı yok: {{env.x}} / {{secret.x}} kullanılamaz.
        assertBadRequest(saveSteps(login, "{\"type\": \"DELAY\", \"delayMs\": 1, \"condition\": \"{{env.kanal}} == 'X'\"}"),
                "{{env.kanal}} burada kullanılamaz");
        // Koşul adımdan önce hesaplanır: kendi çıktısını göremez.
        assertBadRequest(saveSteps(login, "{\"testCaseId\": " + login + ", \"key\": \"b\", "
                + "\"condition\": \"{{steps.b.httpStatus}} == 200\"}"), "'b' adımı bu adımın kendisi");
        // Beklemenin çıktısı yok; atama adımının çıktısı yalnızca atadıkları.
        assertBadRequest(saveSteps(login, "{\"type\": \"DELAY\", \"key\": \"bekle\", \"delayMs\": 1}",
                "{\"type\": \"SET_VARIABLE\", \"key\": \"h\", \"assignments\": [{\"name\": \"a\", \"formula\": \"{{steps.bekle.x}}\"}]}"),
                "'bekle' adımı bir bekleme adımı, çıktısı yok");
        assertBadRequest(saveSteps(login,
                "{\"type\": \"SET_VARIABLE\", \"key\": \"h\", \"assignments\": [{\"name\": \"a\", \"formula\": \"1\"}]}",
                "{\"type\": \"DELAY\", \"delayMs\": 1, \"condition\": \"{{steps.h.b}} == 1\"}"),
                "'h' adımı 'b' değişkenini atamıyor. Çıktıları: a.");
        // Koşulda kullanılan düz değişkenin de varsayılanı olmalı (senaryo değişken sormadan çalışır).
        assertBadRequest(saveSteps(login, "{\"type\": \"DELAY\", \"delayMs\": 1, \"condition\": \"{{kanal}} == 'X'\"}"),
                "Senaryonun istediği değişkenlere varsayılan değer girin: kanal");
        // Koşulda {{data.x}} varsa veri seti bağlanmalı.
        assertBadRequest(saveSteps(login, "{\"type\": \"DELAY\", \"delayMs\": 1, \"condition\": \"{{data.tip}} == 'X'\"}"),
                "Adımlar veri seti değişkeni kullanıyor");
    }

    private static void assertBadRequest(MvcTestResult result, String message) {
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains(message);
    }

    private long login() {
        return createTest("""
                {"name": "Token al", "method": "POST", "path": "/auth/token", "body": "{}",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}],
                 "extractions": [{"variable": "accessToken", "source": "JSON_PATH", "expression": "$.access_token"}]}
                """);
    }

    private long createPayment() {
        return createTest("""
                {"name": "Ödeme oluştur", "method": "POST", "path": "/payments", "body": "{}",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "201"}],
                 "extractions": [{"variable": "paymentId", "source": "JSON_PATH", "expression": "$.id"},
                                 {"variable": "bakiye", "source": "JSON_PATH", "expression": "$.balance"}]}
                """);
    }

    private long createTest(String json) {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", bank.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private long createDataset(String name, String columnsJson, String rowsJson) {
        MvcTestResult result = mvc.post().uri("/api/datasets")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + "\", \"columns\": " + columnsJson + ", \"rows\": " + rowsJson + "}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult save(String json) {
        return mvc.post().uri("/api/scenarios").contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    /** İlk adımı "login" testi olan, ardından verilen adımları içeren senaryoyu kaydetmeyi dener. */
    private MvcTestResult saveSteps(long login, String... steps) {
        return save("{\"name\": \"S\", \"steps\": [{\"testCaseId\": " + login + ", \"key\": \"login\"}, "
                + String.join(", ", steps) + "]}");
    }

    private long createScenario(String json) {
        MvcTestResult result = save(json);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult run(long scenarioId) {
        return mvc.post().uri("/api/scenarios/{id}/run", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {\"" + bank.getId() + "\": " + dev.getId() + "}}")
                .exchange();
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
