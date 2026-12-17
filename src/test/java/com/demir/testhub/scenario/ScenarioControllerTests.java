package com.demir.testhub.scenario;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.dataset.DatasetRepository;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.jayway.jsonpath.JsonPath;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Senaryo uçtan uca testi: testleri kaydet → senaryoya diz → çalıştır.
 * Hedef olarak 127.0.0.1'de küçük bir sahte ödeme servisi (TestRunControllerTests ile aynı yöntem).
 *
 * Senaryolar projelerden bağımsız (V14): token adımı "Auth" projesinin, ödeme adımları "PayHub" projesinin
 * testleri. Çalıştırırken her proje için ayrı bir ortam seçilir.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ScenarioControllerTests {

    private static final String TOKEN = "tok-scenario-0123456789";

    private static HttpServer server;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final ScenarioRepository scenarioRepository;
    private final DatasetRepository datasetRepository;

    private Project auth;
    private Project payHub;
    private Environment authDev;
    private Environment payHubDev;

    @Autowired
    ScenarioControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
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
        // POST /payments → yeni ödeme; GET /payments/{id} → yalnızca doğru token ile.
        server.createContext("/payments", exchange -> {
            boolean authorized = ("Bearer " + TOKEN).equals(exchange.getRequestHeaders().getFirst("Authorization"));
            if (!authorized) {
                respond(exchange, 401, "{\"error\": \"unauthorized\"}");
            } else if (exchange.getRequestMethod().equals("POST")) {
                respond(exchange, 201, "{\"id\": \"PAY-9\", \"status\": \"PENDING\"}");
            } else {
                String id = exchange.getRequestURI().getPath().replace("/payments/", "");
                respond(exchange, 200, "{\"id\": \"" + id + "\", \"status\": \"COMPLETED\"}");
            }
        });
        // POST /transfers (veri seti testleri): tutar > 0 ise 201 SUCCESS, değilse 422 INVALID_AMOUNT.
        // Gelen tutarı ve para birimini yanıtta geri yollar; adım hangi satırın değeriyle gitti, görülsün.
        server.createContext("/transfers", exchange -> {
            if (!("Bearer " + TOKEN).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                respond(exchange, 401, "{\"error\": \"unauthorized\"}");
                return;
            }
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Matcher amount = Pattern.compile("\"amount\"\\s*:\\s*(-?\\d+)").matcher(body);
            Matcher currency = Pattern.compile("\"currency\"\\s*:\\s*\"(\\w*)\"").matcher(body);
            long value = amount.find() ? Long.parseLong(amount.group(1)) : 0;
            String code = value > 0 ? "SUCCESS" : "INVALID_AMOUNT";
            respond(exchange, value > 0 ? 201 : 422, "{\"code\": \"" + code + "\", \"amount\": " + value
                    + ", \"currency\": \"" + (currency.find() ? currency.group(1) : "") + "\"}");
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
        // Senaryolar projeyle birlikte silinmez (V14); önce onları temizliyoruz. Veri setleri senaryolardan sonra
        // (senaryo veri setine başvurur).
        scenarioRepository.deleteAll();
        datasetRepository.deleteAll();
        projectRepository.deleteAll();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        auth = projectRepository.save(new Project("Auth", null));
        payHub = projectRepository.save(new Project("PayHub", null));
        authDev = environmentRepository.save(new Environment(auth, "DEV", baseUrl));
        payHubDev = environmentRepository.save(new Environment(payHub, "DEV", baseUrl));
    }

    // Spec'teki "ödeme yaşam döngüsü"nün kısa hali: token (Auth) → ödeme oluştur → ödemeyi sorgula (PayHub).
    @Test
    void stepsFromDifferentProjectsShareVariablesAndTokenStaysMasked() throws Exception {
        long scenarioId = createScenario("Ödeme yaşam döngüsü", authenticate(), createPayment(), getPayment());

        MvcTestResult result = run(scenarioId, "{}");

        assertThat(result).hasStatusOk();
        // Her adım kendi projesinin ortamında çalıştı; hangi projede olduğu sonuçta görünür.
        assertThat(result).bodyJson().extractingPath("$.environments.length()").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.steps[0].projectName").isEqualTo("Auth");
        assertThat(result).bodyJson().extractingPath("$.steps[0].result.environmentId").isEqualTo(authDev.getId().intValue());
        assertThat(result).bodyJson().extractingPath("$.steps[1].projectName").isEqualTo("PayHub");
        assertThat(result).bodyJson().extractingPath("$.steps[1].result.environmentId").isEqualTo(payHubDev.getId().intValue());
        assertThat(result).bodyJson().extractingPath("$.runId").isNotNull();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.passedSteps").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.totalSteps").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.steps[1].result.extractions[0].value").isEqualTo("PAY-9");
        // 3. adımın isteği 2. adımda çekilen paymentId ile gitti.
        assertThat(result).bodyJson().extractingPath("$.steps[2].result.exchange.url").asString().endsWith("/payments/PAY-9");
        // 1. adımda çekilen token sonraki adımların isteklerinde de görünmüyor.
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain(TOKEN);
    }

    @Test
    void failingStepStopsScenarioAndSkipsTheRest() {
        // Token alınmadan ödeme oluşturmak 401 döner → 1. adım kalır.
        long scenarioId = createScenario("Tokensız", createPayment(), getPayment());

        MvcTestResult result = run(scenarioId, "{\"accessToken\": \"yanlis\"}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.passedSteps").isEqualTo(0);
        assertThat(result).bodyJson().extractingPath("$.steps[0].status").isEqualTo("FAILED");
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("SKIPPED");
        assertThat(result).bodyJson().extractingPath("$.steps[1].result").isNull();
    }

    @Test
    void createUpdateListAndDelete() {
        long token = authenticate();
        long create = createPayment();
        // Aynı test iki kez adım olabilir.
        long scenarioId = createScenario("S1", token, create, create);

        MvcTestResult updated = mvc.put().uri("/api/scenarios/{id}", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"S1 yeni\", \"testCaseIds\": [" + create + ", " + token + "]}")
                .exchange();
        assertThat(updated).hasStatusOk();
        assertThat(updated).bodyJson().extractingPath("$.steps.length()").isEqualTo(2);
        assertThat(updated).bodyJson().extractingPath("$.steps[0].testCaseName").isEqualTo("Ödeme oluştur");
        assertThat(updated).bodyJson().extractingPath("$.steps[1].position").isEqualTo(2);

        // Projeler adımlarda ilk geçtikleri sırayla: önce PayHub (ödeme oluştur), sonra Auth.
        assertThat(updated).bodyJson().extractingPath("$.projects[0].name").isEqualTo("PayHub");
        assertThat(updated).bodyJson().extractingPath("$.projects[1].name").isEqualTo("Auth");

        MvcTestResult list = mvc.get().uri("/api/scenarios").exchange();
        assertThat(list).bodyJson().extractingPath("$[0].name").isEqualTo("S1 yeni");
        assertThat(list).bodyJson().extractingPath("$[0].steps[1].method").isEqualTo("POST");
        assertThat(list).bodyJson().extractingPath("$[0].steps[1].projectName").isEqualTo("Auth");

        assertThat(mvc.delete().uri("/api/scenarios/{id}", scenarioId)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/scenarios/{id}", scenarioId)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void invalidScenariosAreRejected() {
        long token = authenticate();
        createScenario("S1", token);

        assertThat(save("{\"name\": \"Boş\", \"testCaseIds\": []}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("{\"name\": \"Null adım\", \"testCaseIds\": [null]}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("{\"name\": \"S1\", \"testCaseIds\": [" + token + "]}")).hasStatus(HttpStatus.CONFLICT);
        assertThat(save("{\"name\": \"Yok\", \"testCaseIds\": [999999]}")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void everyProjectNeedsItsOwnEnvironment() {
        long scenarioId = createScenario("Ödeme", authenticate(), createPayment());

        // PayHub için ortam seçilmedi → 400.
        assertThat(runWith(scenarioId, "{\"" + auth.getId() + "\": " + authDev.getId() + "}"))
                .hasStatus(HttpStatus.BAD_REQUEST);
        // PayHub'a Auth'un ortamı verildi → 404 (ortam o projenin değil).
        assertThat(runWith(scenarioId, "{\"" + auth.getId() + "\": " + authDev.getId() + ", \""
                + payHub.getId() + "\": " + authDev.getId() + "}"))
                .hasStatus(HttpStatus.NOT_FOUND);
        // Ortam haritası hiç yok → 400.
        assertThat(mvc.post().uri("/api/scenarios/{id}/run", scenarioId)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void inputVariablesNeedDefaultsBeforeTheScenarioIsSaved() throws Exception {
        // accessToken 1. adımda çekiliyor; odemeNo hiçbir adımda çekilmiyor → dışarıdan gelmeli.
        // {{$uuid}} hazır değişken: sayılmaz.
        long token = authenticate();
        long query = getPaymentByInput();

        // Senaryo tek tıkla çalıştığı için odemeNo'nun varsayılanı olmadan kaydedilemez.
        MvcTestResult rejected = save("{\"name\": \"Ödeme sorgula\", \"testCaseIds\": [" + token + ", " + query + "]}");
        assertThat(rejected).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(rejected.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Senaryonun istediği değişkenlere varsayılan değer girin: odemeNo");

        MvcTestResult saved = save("{\"name\": \"Ödeme sorgula\", \"testCaseIds\": [" + token + ", " + query + "],"
                + " \"defaultVariables\": {\"odemeNo\": \"PAY-7\"}}");
        assertThat(saved).hasStatus(HttpStatus.CREATED);
        assertThat(saved).bodyJson().extractingPath("$.inputVariables").asArray().containsExactly("odemeNo");
        long scenarioId = idFrom(saved);

        // Çalıştırma anındaki denetim de duruyor: boş değer girilmemiş sayılır, senaryo hiç başlamaz.
        MvcTestResult blank = run(scenarioId, "{\"odemeNo\": \"  \"}");
        assertThat(blank).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(blank.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Eksik başlangıç değişkeni: odemeNo");

        MvcTestResult result = run(scenarioId, "{}");
        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.steps[1].result.exchange.url").asString().endsWith("/payments/PAY-7");
    }

    @Test
    void defaultVariablesAreUsedUnlessOverriddenAtRunTime() throws Exception {
        long token = authenticate();
        long query = getPaymentByInput();
        MvcTestResult saved = save("{\"name\": \"Varsayılanlı\", \"testCaseIds\": [" + token + ", " + query + "],"
                + " \"defaultVariables\": {\"odemeNo\": \"PAY-5\"}}");
        assertThat(saved).hasStatus(HttpStatus.CREATED);
        assertThat(saved).bodyJson().extractingPath("$.defaultVariables.odemeNo").isEqualTo("PAY-5");
        long scenarioId = idFrom(saved);

        // Girilmedi → varsayılan kullanılır.
        MvcTestResult withDefault = run(scenarioId, "{}");
        assertThat(withDefault).hasStatusOk();
        assertThat(withDefault).bodyJson().extractingPath("$.steps[1].result.exchange.url").asString().endsWith("/payments/PAY-5");

        // Girildi → girilen kazanır.
        MvcTestResult overridden = run(scenarioId, "{\"odemeNo\": \"PAY-8\"}");
        assertThat(overridden).bodyJson().extractingPath("$.steps[1].result.exchange.url").asString().endsWith("/payments/PAY-8");

        // İstenen değişkenin varsayılanı silinerek kaydedilemez.
        MvcTestResult updated = mvc.put().uri("/api/scenarios/{id}", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Varsayılanlı\", \"testCaseIds\": [" + token + ", " + query + "]}")
                .exchange();
        assertThat(updated).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void secretsCannotBeSavedAsDefaults() {
        long token = authenticate();

        MvcTestResult secret = save("{\"name\": \"Sırlı\", \"testCaseIds\": [" + token + "],"
                + " \"defaultVariables\": {\"accessToken\": \"abc\"}}");
        assertThat(secret).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("{\"name\": \"Geçersiz ad\", \"testCaseIds\": [" + token + "],"
                + " \"defaultVariables\": {\"1kotu ad\": \"x\"}}")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void testAndProjectUsedInScenarioCannotBeDeleted() {
        long token = authenticate();
        long scenarioId = createScenario("S1", token, createPayment());

        assertThat(mvc.delete().uri("/api/projects/{p}/test-cases/{id}", auth.getId(), token))
                .hasStatus(HttpStatus.CONFLICT);
        // Proje silinseydi senaryo sessizce bir adım kaybederdi; bu yüzden proje de silinemez.
        assertThat(mvc.delete().uri("/api/projects/{p}", auth.getId())).hasStatus(HttpStatus.CONFLICT);

        // Senaryo silinince proje de silinebilir.
        assertThat(mvc.delete().uri("/api/scenarios/{id}", scenarioId)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.delete().uri("/api/projects/{p}", auth.getId())).hasStatus(HttpStatus.NO_CONTENT);
    }

    @Test
    void testCanBeDeletedAfterItsScenarioIsDeleted() {
        long token = authenticate();
        long scenarioId = createScenario("S1", token);
        mvc.delete().uri("/api/scenarios/{id}", scenarioId).exchange();

        assertThat(mvc.delete().uri("/api/projects/{p}/test-cases/{id}", auth.getId(), token))
                .hasStatus(HttpStatus.NO_CONTENT);
    }

    // Mimari belgedeki "veriye dayalı test": aynı transfer senaryosu veri setinin her satırıyla bir kez çalışır.
    @Test
    void datasetRunsTheScenarioOncePerRow() throws Exception {
        long datasetId = createDataset("Transfer verileri", TRANSFER_COLUMNS, """
                [{"amount": "1000", "currency": "KGS", "expectedStatus": "201", "expectedCode": "SUCCESS"},
                 {"amount": "0", "currency": "KGS", "expectedStatus": "422", "expectedCode": "INVALID_AMOUNT"},
                 {"amount": "-5", "currency": "KGS", "expectedStatus": "201", "expectedCode": "SUCCESS"},
                 {"amount": "7", "currency": "USD", "expectedStatus": "201", "expectedCode": "SUCCESS"}]
                """);
        long scenarioId = createScenarioWithDataset("Para transferi", datasetId, authenticate(), transfer());

        MvcTestResult result = run(scenarioId, "{}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.dataset.name").isEqualTo("Transfer verileri");
        // 3. satırın beklentisi yanlış (eksi tutar reddedilir): o iterasyon kalır ama diğerleri yine çalışır.
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.passedIterations").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.totalIterations").isEqualTo(4);
        assertThat(result).bodyJson().extractingPath("$.iterations[2].status").isEqualTo("FAILED");
        assertThat(result).bodyJson().extractingPath("$.iterations[2].passedSteps").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.iterations[3].status").isEqualTo("PASSED");
        // Adım sayıları tüm iterasyonların toplamı: 4 satır × 2 adım, 3. satırda 1 adım kaldı.
        assertThat(result).bodyJson().extractingPath("$.totalSteps").isEqualTo(8);
        assertThat(result).bodyJson().extractingPath("$.passedSteps").isEqualTo(7);
        assertThat(result).bodyJson().extractingPath("$.steps").asArray().isEmpty();
        // Her iterasyon kendi satırının değerleriyle gitti; negatif durum (2. satır, 422) de beklendiği gibi geçti.
        assertThat(result).bodyJson().extractingPath("$.iterations[0].data.amount").isEqualTo("1000");
        assertThat(result).bodyJson().extractingPath("$.iterations[1].status").isEqualTo("PASSED");
        assertThat(result).bodyJson().extractingPath("$.iterations[3].steps[1].result.exchange.body").asString()
                .contains("\"currency\": \"USD\"").contains("\"amount\": 7");
        // Her iterasyon kendi token'ını aldı ve kullandı; token yanıtta hiçbir yerde görünmüyor.
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain(TOKEN);

        // Geçmişte iterasyon sayısıyla görünür ("3/4").
        Number runId = JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.runId");
        MvcTestResult history = mvc.get().uri("/api/runs/{id}", runId.longValue()).exchange();
        assertThat(history).bodyJson().extractingPath("$.summary.passedCount").isEqualTo(3);
        assertThat(history).bodyJson().extractingPath("$.summary.totalCount").isEqualTo(4);
        assertThat(history).bodyJson().extractingPath("$.result.iterations.length()").isEqualTo(4);
    }

    @Test
    void datasetColumnsAreCheckedWhenSavingAndRunning() {
        long token = authenticate();
        long transfer = transfer();

        // Adımlar {{data.amount}} kullanıyor ama veri seti bağlı değil.
        MvcTestResult noDataset = save("{\"name\": \"V\", \"testCaseIds\": [" + token + ", " + transfer + "]}");
        assertThat(noDataset).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(noDataset).bodyJson().extractingPath("$.detail").asString().contains("veri seti bağlayın");

        // Veri setinde expectedCode sütunu yok.
        long partial = createDataset("Eksik", "[\"amount\", \"currency\", \"expectedStatus\"]", "[]");
        MvcTestResult missingColumn = save("{\"name\": \"V\", \"testCaseIds\": [" + token + ", " + transfer + "],"
                + " \"datasetId\": " + partial + "}");
        assertThat(missingColumn).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(missingColumn).bodyJson().extractingPath("$.detail").asString().contains("şu sütunlar yok: expectedCode");

        // Boş veri seti bağlanabilir (satırlar sonra eklenir) ama çalıştırılamaz.
        long empty = createDataset("Boş", TRANSFER_COLUMNS, "[]");
        long scenarioId = createScenarioWithDataset("Boş veri", empty, token, transfer);
        MvcTestResult emptyRun = run(scenarioId, "{}");
        assertThat(emptyRun).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(emptyRun).bodyJson().extractingPath("$.detail").asString().contains("boş");

        // "data." ile başlayan değişken varsayılan olarak girilemez: değeri veri setinden gelir.
        MvcTestResult dataDefault = save("{\"name\": \"D\", \"testCaseIds\": [" + token + "],"
                + " \"defaultVariables\": {\"data.amount\": \"1\"}}");
        assertThat(dataDefault).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(dataDefault).bodyJson().extractingPath("$.detail").asString().contains("veri setinden gelir");

        // Test setleri veri setiyle çalışmaz; {{data.x}} kullanan test eklenemez.
        MvcTestResult suite = mvc.post().uri("/api/test-suites")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Veri setli set\", \"testCaseIds\": [" + transfer + "]}")
                .exchange();
        assertThat(suite).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(suite).bodyJson().extractingPath("$.detail").asString().contains("Test setlerine veri seti bağlanamaz");
    }

    // 1000 satırlık bir çalıştırmanın her yanıtı saklansa geçmiş tablosu şişerdi: ilk 20 iterasyon ve sonrasında
    // kalanlar ayrıntılı, diğerlerinde yalnızca durum, süre ve doğrulama sonuçları var.
    @Test
    void onlyFirstAndFailingIterationsKeepFullDetails() {
        StringBuilder rows = new StringBuilder("[");
        for (int i = 1; i <= 22; i++) {
            // 22. satır 0 tutarlı: 422 döner, SUCCESS beklendiği için kalır.
            String amount = i == 22 ? "0" : "5";
            rows.append(i == 1 ? "" : ",").append("{\"amount\": \"").append(amount)
                    .append("\", \"currency\": \"KGS\", \"expectedStatus\": \"201\", \"expectedCode\": \"SUCCESS\"}");
        }
        long datasetId = createDataset("Uzun", TRANSFER_COLUMNS, rows.append("]").toString());
        long scenarioId = createScenarioWithDataset("Uzun transfer", datasetId, authenticate(), transfer());

        MvcTestResult result = run(scenarioId, "{}");

        assertThat(result).bodyJson().extractingPath("$.passedIterations").isEqualTo(21);
        assertThat(result).bodyJson().extractingPath("$.iterations[19].detailed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.iterations[19].steps[1].result.exchange.body").isNotNull();
        // 21. iterasyon geçti ve ilk 20'de değil: gövde yok ama süre ve doğrulamalar duruyor.
        assertThat(result).bodyJson().extractingPath("$.iterations[20].detailed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.iterations[20].steps[1].result.exchange.body").isNull();
        assertThat(result).bodyJson().extractingPath("$.iterations[20].steps[1].result.exchange.durationMs").isNotNull();
        assertThat(result).bodyJson().extractingPath("$.iterations[20].steps[1].result.assertions.length()").isEqualTo(2);
        // 22. iterasyon kaldı: ayrıntılı.
        assertThat(result).bodyJson().extractingPath("$.iterations[21].detailed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.iterations[21].steps[1].result.exchange.body").isNotNull();
    }

    // ---- Faz 2: adım anahtarları ve {{steps.anahtar.degisken}} ----

    @Test
    void stepKeysAreGeneratedFromTestNamesWhenNotGiven() {
        long token = authenticate();
        long scenarioId = createScenario("Anahtarlar", token, createPayment(), getPayment(), token);

        MvcTestResult scenario = mvc.get().uri("/api/scenarios/{id}", scenarioId).exchange();

        // "Token al" → tokenAl; Türkçe harfler çevrilir; aynı test ikinci kez geçince sonuna 2 eklenir.
        assertThat(scenario).bodyJson().extractingPath("$.steps[*].key").asArray()
                .containsExactly("tokenAl", "odemeOlustur", "odemeyiSorgula", "tokenAl2");
    }

    @Test
    void laterStepsUseEarlierStepOutputsByKey() {
        long scenarioId = createScenarioWithSteps("Anahtarla",
                step(authenticate(), "login"), step(createPayment(), "pay"), step(getPaymentByStep(), "check"));

        MvcTestResult result = run(scenarioId, "{}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.steps[*].key").asArray().containsExactly("login", "pay", "check");
        assertThat(result).bodyJson().extractingPath("$.steps[2].result.exchange.url").asString().endsWith("/payments/PAY-9");
        // {{steps.login.accessToken}} da adı sır gibi: sonraki adımlarda maskeli.
        assertThat(result).bodyText().doesNotContain(TOKEN);
    }

    @Test
    void invalidStepReferencesAreRejectedWhenSaving() {
        long token = authenticate();
        long pay = createPayment();
        long check = getPaymentByStep();

        // Anahtarlar testlerden üretildi (tokenAl, odemeOlustur): "login" ve "pay" adlı adım yok.
        assertBadRequest(save("{\"name\": \"S\", \"testCaseIds\": [" + token + ", " + pay + ", " + check + "]}"),
                "senaryoda 'pay' anahtarlı adım yok");
        // Sıra yanlış: ödeme adımından ÖNCE onun çıktısı kullanılamaz.
        assertBadRequest(saveSteps("S", step(token, "login"), step(check, "check"), step(pay, "pay")),
                "'pay' adımı bu adımdan sonra çalışıyor");
        // pay adımı paymentId çekiyor ama refreshToken çekmiyor.
        long refresh = createTest(payHub, """
                {"name": "Yenile", "method": "GET", "path": "/payments/1",
                 "headers": [{"name": "Authorization", "value": "Bearer {{steps.login.refreshToken}}"}]}
                """);
        assertBadRequest(saveSteps("S", step(token, "login"), step(refresh, "r")),
                "'refreshToken' değişkenini yanıttan çekmiyor. Çıktıları: httpStatus, accessToken");
        assertBadRequest(saveSteps("S", step(token, "login"), step(pay, "Login")), "Aynı adım anahtarı iki kez");
        assertBadRequest(saveSteps("S", step(token, "1login")), "anahtarı geçersiz");
        // Test setinde testler bağımsız: adım çıktısı kullanan test eklenemez.
        assertBadRequest(mvc.post().uri("/api/test-suites").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Set\", \"testCaseIds\": [" + check + "]}").exchange(),
                "Test setlerinde adım çıktısı kullanılamaz");
    }

    @Test
    void stepReferencesAreCheckedAgainBeforeRunning() {
        long token = authenticate();
        long check = createTest(payHub, """
                {"name": "Token ile sorgula", "method": "GET", "path": "/payments/PAY-1",
                 "headers": [{"name": "Authorization", "value": "Bearer {{steps.login.accessToken}}"}]}
                """);
        long scenarioId = createScenarioWithSteps("Sonradan bozulan", step(token, "login"), step(check, "check"));
        // Senaryo kaydedildikten sonra login testinden token çekimi kaldırıldı.
        MvcTestResult updated = mvc.put().uri("/api/projects/{p}/test-cases/{id}", auth.getId(), token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Token al\", \"method\": \"POST\", \"path\": \"/auth/token\", \"body\": \"{}\"}")
                .exchange();
        assertThat(updated).hasStatusOk();

        // Yarıda "Tanımsız değişken" ile kalmak yerine çalıştırmadan önce 400.
        assertBadRequest(run(scenarioId, "{}"), "'login' adımının testi ('Token al') 'accessToken' değişkenini "
                + "yanıttan çekmiyor. Çıktıları: httpStatus.");
    }

    @Test
    void numberColumnIsSentAsJsonNumber() {
        // Gövdede tırnaklı yazım: "amount": "{{data.amount}}". Sütun Sayı ise tırnaklar kalkar (100),
        // Metin ise kalır ("100"). Sahte servis yalnızca tırnaksız sayıyı tutar olarak okur.
        long transfer = createTest(payHub, """
                {"name": "Transfer (tırnaklı)", "method": "POST", "path": "/transfers",
                 "body": "{\\"amount\\": \\"{{data.amount}}\\", \\"currency\\": \\"{{data.currency}}\\", \\"row\\": \\"{{run.iteration}}\\"}",
                 "headers": [{"name": "Authorization", "value": "Bearer {{steps.login.accessToken}}"}],
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "201"}]}
                """);
        String rows = "[{\"amount\": \"100\", \"currency\": \"KGS\"}, {\"amount\": \"7\", \"currency\": \"USD\"}]";
        long typed = datasetWithTypes("Türlü", rows, "{\"amount\": \"NUMBER\"}");
        long untyped = datasetWithTypes("Türsüz", rows, "{}");

        MvcTestResult withNumbers = run(createScenarioWithSteps("Türlü transfer", typed,
                step(authenticate(), "login"), step(transfer, "transfer")), "{}");

        assertThat(withNumbers).bodyJson().extractingPath("$.passedIterations").isEqualTo(2);
        assertThat(withNumbers).bodyJson().extractingPath("$.iterations[1].steps[1].result.exchange.body").asString()
                .contains("\"amount\": 7").contains("\"currency\": \"USD\"");

        MvcTestResult withText = run(createScenarioWithSteps("Türsüz transfer", untyped,
                step(authenticate2(), "login"), step(transfer, "transfer")), "{}");

        // Metin "100" tutar sayılmadı → 422: tür gerçekten isteği değiştiriyor.
        assertThat(withText).bodyJson().extractingPath("$.passedIterations").isEqualTo(0);
    }

    private record Step(long testCaseId, String key) {
    }

    private static Step step(long testCaseId, String key) {
        return new Step(testCaseId, key);
    }

    private MvcTestResult saveSteps(String name, Step... steps) {
        return saveSteps(name, null, steps);
    }

    private MvcTestResult saveSteps(String name, Long datasetId, Step... steps) {
        StringBuilder json = new StringBuilder();
        for (Step step : steps) {
            json.append(json.isEmpty() ? "" : ", ")
                    .append("{\"testCaseId\": ").append(step.testCaseId()).append(", \"key\": \"").append(step.key()).append("\"}");
        }
        return save("{\"name\": \"" + name + "\", \"steps\": [" + json + "], \"datasetId\": " + datasetId + "}");
    }

    private long createScenarioWithSteps(String name, Step... steps) {
        return createScenarioWithSteps(name, null, steps);
    }

    private long createScenarioWithSteps(String name, Long datasetId, Step... steps) {
        MvcTestResult result = saveSteps(name, datasetId, steps);
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private long datasetWithTypes(String name, String rowsJson, String typesJson) {
        MvcTestResult result = mvc.post().uri("/api/datasets")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + "\", \"columns\": [\"amount\", \"currency\"], \"rows\": " + rowsJson
                        + ", \"columnTypes\": " + typesJson + "}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    /** Aynı projede ikinci bir "Token al" (test adları projede tekil). */
    private long authenticate2() {
        return createTest(auth, """
                {"name": "Token al 2", "method": "POST", "path": "/auth/token", "body": "{}",
                 "extractions": [{"variable": "accessToken", "source": "JSON_PATH", "expression": "$.access_token"}]}
                """);
    }

    /** Token ve ödeme numarası açıkça hangi adımdan geldiğini söyleyerek: {{steps.anahtar.degisken}}. */
    private long getPaymentByStep() {
        return createTest(payHub, """
                {"name": "Ödemeyi adımdan sorgula", "method": "GET", "path": "/payments/{id}",
                 "pathParams": {"id": "{{steps.pay.paymentId}}"},
                 "headers": [{"name": "Authorization", "value": "Bearer {{steps.login.accessToken}}"}],
                 "assertions": [{"type": "JSON_PATH", "target": "$.id", "operator": "EQUALS",
                                 "expected": "{{steps.pay.paymentId}}"}]}
                """);
    }

    private static void assertBadRequest(MvcTestResult result, String message) {
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains(message);
    }

    private static final String TRANSFER_COLUMNS = "[\"amount\", \"currency\", \"expectedStatus\", \"expectedCode\"]";

    /** Tutar ve para birimi veri setinden gelir; beklenen durum kodu ve sonuç kodu da (negatif testler için). */
    private long transfer() {
        return createTest(payHub, """
                {"name": "Transfer yap", "method": "POST", "path": "/transfers",
                 "body": "{\\"amount\\": {{data.amount}}, \\"currency\\": \\"{{data.currency}}\\"}",
                 "headers": [{"name": "Authorization", "value": "Bearer {{accessToken}}"}],
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "{{data.expectedStatus}}"},
                                {"type": "JSON_PATH", "target": "$.code", "operator": "EQUALS",
                                 "expected": "{{data.expectedCode}}"}]}
                """);
    }

    private long createDataset(String name, String columnsJson, String rowsJson) {
        MvcTestResult result = mvc.post().uri("/api/datasets")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"" + name + "\", \"columns\": " + columnsJson + ", \"rows\": " + rowsJson + "}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private long createScenarioWithDataset(String name, long datasetId, long... testCaseIds) {
        StringBuilder ids = new StringBuilder();
        for (long id : testCaseIds) {
            ids.append(ids.isEmpty() ? "" : ",").append(id);
        }
        MvcTestResult result = save("{\"name\": \"" + name + "\", \"testCaseIds\": [" + ids + "], \"datasetId\": "
                + datasetId + "}");
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private long authenticate() {
        return createTest(auth, """
                {"name": "Token al", "method": "POST", "path": "/auth/token", "body": "{}",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}],
                 "extractions": [{"variable": "accessToken", "source": "JSON_PATH", "expression": "$.access_token"}]}
                """);
    }

    private long createPayment() {
        return createTest(payHub, """
                {"name": "Ödeme oluştur", "method": "POST", "path": "/payments", "body": "{\\"amount\\": 10}",
                 "headers": [{"name": "Authorization", "value": "Bearer {{accessToken}}"}],
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "201"}],
                 "extractions": [{"variable": "paymentId", "source": "JSON_PATH", "expression": "$.id"}]}
                """);
    }

    private long getPayment() {
        return createTest(payHub, """
                {"name": "Ödemeyi sorgula", "method": "GET", "path": "/payments/{id}",
                 "pathParams": {"id": "{{paymentId}}"},
                 "headers": [{"name": "Authorization", "value": "Bearer {{accessToken}}"}],
                 "assertions": [{"type": "JSON_PATH", "target": "$.status", "operator": "EQUALS", "expected": "COMPLETED"}]}
                """);
    }

    /** Ödeme numarası dışarıdan gelir (çalıştırırken ya da varsayılan); istek kimliği her seferinde yeni. */
    private long getPaymentByInput() {
        return createTest(payHub, """
                {"name": "Ödemeyi numarayla sorgula", "method": "GET", "path": "/payments/{id}",
                 "pathParams": {"id": "{{odemeNo}}"},
                 "headers": [{"name": "Authorization", "value": "Bearer {{accessToken}}"},
                             {"name": "X-Request-Id", "value": "{{$uuid}}"}],
                 "assertions": [{"type": "JSON_PATH", "target": "$.id", "operator": "EQUALS", "expected": "{{odemeNo}}"}]}
                """);
    }

    private long createTest(Project project, String json) {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", project.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult save(String json) {
        return mvc.post().uri("/api/scenarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    private long createScenario(String name, long... testCaseIds) {
        StringBuilder ids = new StringBuilder();
        for (long id : testCaseIds) {
            ids.append(ids.isEmpty() ? "" : ",").append(id);
        }
        MvcTestResult result = save("{\"name\": \"" + name + "\", \"testCaseIds\": [" + ids + "]}");
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    /** Her iki proje kendi DEV ortamında. */
    private MvcTestResult run(long scenarioId, String variablesJson) {
        return mvc.post().uri("/api/scenarios/{id}/run", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {\"" + auth.getId() + "\": " + authDev.getId() + ", \""
                        + payHub.getId() + "\": " + payHubDev.getId() + "}, \"variables\": " + variablesJson + "}")
                .exchange();
    }

    private MvcTestResult runWith(long scenarioId, String environmentsJson) {
        return mvc.post().uri("/api/scenarios/{id}/run", scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": " + environmentsJson + "}")
                .exchange();
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
