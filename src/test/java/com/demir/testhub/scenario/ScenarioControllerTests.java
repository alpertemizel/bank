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

    private Project payHub;
    private Environment dev;

    @Autowired
    ScenarioControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                            EnvironmentRepository environmentRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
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
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    // Spec'teki "ödeme yaşam döngüsü"nün kısa hali: token → ödeme oluştur → ödemeyi sorgula.
    @Test
    void stepsShareExtractedVariablesAndTokenStaysMasked() throws Exception {
        long scenarioId = createScenario("Ödeme yaşam döngüsü", authenticate(), createPayment(), getPayment());

        MvcTestResult result = run(scenarioId, "{}");

        assertThat(result).hasStatusOk();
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
        long auth = authenticate();
        long create = createPayment();
        // Aynı test iki kez adım olabilir.
        long scenarioId = createScenario("S1", auth, create, create);

        MvcTestResult updated = mvc.put().uri("/api/projects/{p}/scenarios/{id}", payHub.getId(), scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"S1 yeni\", \"testCaseIds\": [" + create + ", " + auth + "]}")
                .exchange();
        assertThat(updated).hasStatusOk();
        assertThat(updated).bodyJson().extractingPath("$.steps.length()").isEqualTo(2);
        assertThat(updated).bodyJson().extractingPath("$.steps[0].testCaseName").isEqualTo("Ödeme oluştur");
        assertThat(updated).bodyJson().extractingPath("$.steps[1].position").isEqualTo(2);

        MvcTestResult list = mvc.get().uri("/api/projects/{p}/scenarios", payHub.getId()).exchange();
        assertThat(list).bodyJson().extractingPath("$[0].name").isEqualTo("S1 yeni");
        assertThat(list).bodyJson().extractingPath("$[0].steps[1].method").isEqualTo("POST");

        assertThat(mvc.delete().uri("/api/projects/{p}/scenarios/{id}", payHub.getId(), scenarioId))
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/projects/{p}/scenarios/{id}", payHub.getId(), scenarioId))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void invalidScenariosAreRejected() {
        long auth = authenticate();
        createScenario("S1", auth);

        assertThat(save("{\"name\": \"Boş\", \"testCaseIds\": []}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("{\"name\": \"Null adım\", \"testCaseIds\": [null]}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("{\"name\": \"S1\", \"testCaseIds\": [" + auth + "]}")).hasStatus(HttpStatus.CONFLICT);
        assertThat(save("{\"name\": \"Yok\", \"testCaseIds\": [999999]}")).hasStatus(HttpStatus.NOT_FOUND);

        // Başka projenin testi kullanılamaz.
        Project titan = projectRepository.save(new Project("Titan", null));
        assertThat(mvc.post().uri("/api/projects/{p}/scenarios", titan.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"X\", \"testCaseIds\": [" + auth + "]}"))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void testUsedInScenarioCannotBeDeletedButProjectCan() {
        long auth = authenticate();
        long scenarioId = createScenario("S1", auth);

        assertThat(mvc.delete().uri("/api/projects/{p}/test-cases/{id}", payHub.getId(), auth))
                .hasStatus(HttpStatus.CONFLICT);

        // Proje silinince testler ve senaryolar birlikte gider (bkz. V6__scenario.sql).
        assertThat(mvc.delete().uri("/api/projects/{p}", payHub.getId())).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/projects/{p}/scenarios/{id}", payHub.getId(), scenarioId))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void testCanBeDeletedAfterItsScenarioIsDeleted() {
        long auth = authenticate();
        long scenarioId = createScenario("S1", auth);
        mvc.delete().uri("/api/projects/{p}/scenarios/{id}", payHub.getId(), scenarioId).exchange();

        assertThat(mvc.delete().uri("/api/projects/{p}/test-cases/{id}", payHub.getId(), auth))
                .hasStatus(HttpStatus.NO_CONTENT);
    }

    private long authenticate() {
        return createTest("""
                {"name": "Token al", "method": "POST", "path": "/auth/token", "body": "{}",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}],
                 "extractions": [{"variable": "accessToken", "source": "JSON_PATH", "expression": "$.access_token"}]}
                """);
    }

    private long createPayment() {
        return createTest("""
                {"name": "Ödeme oluştur", "method": "POST", "path": "/payments", "body": "{\\"amount\\": 10}",
                 "headers": [{"name": "Authorization", "value": "Bearer {{accessToken}}"}],
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "201"}],
                 "extractions": [{"variable": "paymentId", "source": "JSON_PATH", "expression": "$.id"}]}
                """);
    }

    private long getPayment() {
        return createTest("""
                {"name": "Ödemeyi sorgula", "method": "GET", "path": "/payments/{id}",
                 "pathParams": {"id": "{{paymentId}}"},
                 "headers": [{"name": "Authorization", "value": "Bearer {{accessToken}}"}],
                 "assertions": [{"type": "JSON_PATH", "target": "$.status", "operator": "EQUALS", "expected": "COMPLETED"}]}
                """);
    }

    private long createTest(String json) {
        MvcTestResult result = mvc.post().uri("/api/projects/{p}/test-cases", payHub.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult save(String json) {
        return mvc.post().uri("/api/projects/{p}/scenarios", payHub.getId())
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

    private MvcTestResult run(long scenarioId, String variablesJson) {
        return mvc.post().uri("/api/projects/{p}/scenarios/{id}/run", payHub.getId(), scenarioId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + dev.getId() + ", \"variables\": " + variablesJson + "}")
                .exchange();
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
