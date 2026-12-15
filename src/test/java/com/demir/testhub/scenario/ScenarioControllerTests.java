package com.demir.testhub.scenario;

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

    private Project auth;
    private Project payHub;
    private Environment authDev;
    private Environment payHubDev;

    @Autowired
    ScenarioControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                            EnvironmentRepository environmentRepository, ScenarioRepository scenarioRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.scenarioRepository = scenarioRepository;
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
        // Senaryolar projeyle birlikte silinmez (V14); önce onları temizliyoruz.
        scenarioRepository.deleteAll();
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
