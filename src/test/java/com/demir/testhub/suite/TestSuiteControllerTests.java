package com.demir.testhub.suite;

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
 * Takım uçtan uca testi: testleri kaydet → takıma koy → çalıştır.
 * Hedef olarak 127.0.0.1'de küçük bir sahte servis (ScenarioControllerTests ile aynı yöntem).
 * Takımlar projelerden bağımsız (V14); çoğu test tek projeyle (PayHub), biri iki projeyle çalışır.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TestSuiteControllerTests {

    private static HttpServer server;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final TestSuiteRepository testSuiteRepository;

    private Project payHub;
    private Environment dev;

    @Autowired
    TestSuiteControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                             EnvironmentRepository environmentRepository, TestSuiteRepository testSuiteRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.testSuiteRepository = testSuiteRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/accounts", exchange -> respond(exchange, 200, "{\"id\": \"ACC-1\"}"));
        server.createContext("/broken", exchange -> respond(exchange, 500, "{\"error\": \"boom\"}"));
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
        // Takımlar projeyle birlikte silinmez (V14); önce onları temizliyoruz.
        testSuiteRepository.deleteAll();
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", "http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @Test
    void failingTestDoesNotStopTheOthers() {
        long ok = createTest("Hesaplar", "/accounts", "200");
        long broken = createTest("Bozuk", "/broken", "200");
        long ok2 = createTest("Hesaplar 2", "/accounts", "200");
        long suiteId = createSuite("Regresyon", ok, broken, ok2);

        MvcTestResult result = run(suiteId, "{}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.passedTests").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.totalTests").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.results[0].passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.results[1].passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.results[1].exchange.status").isEqualTo(500);
        // Kalan testten SONRAKİ test de çalıştı.
        assertThat(result).bodyJson().extractingPath("$.results[2].testCaseName").isEqualTo("Hesaplar 2");
        assertThat(result).bodyJson().extractingPath("$.results[2].passed").isEqualTo(true);
    }

    @Test
    void testsFromDifferentProjectsRunInTheirOwnEnvironments() {
        Project titan = projectRepository.save(new Project("Titan", null));
        Environment titanUat = environmentRepository.save(
                new Environment(titan, "UAT", "http://127.0.0.1:" + server.getAddress().getPort()));
        long payHubTest = createTest("Hesaplar", "/accounts", "200");
        long titanTest = createTest(titan, """
                {"name": "Titan hesap", "method": "GET", "path": "/accounts",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                """);
        long suiteId = createSuite("Çok servisli", payHubTest, titanTest);

        // Titan için ortam seçilmedi → 400.
        assertThat(run(suiteId, "{}")).hasStatus(HttpStatus.BAD_REQUEST);

        MvcTestResult result = mvc.post().uri("/api/test-suites/{id}/run", suiteId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {\"" + payHub.getId() + "\": " + dev.getId() + ", \""
                        + titan.getId() + "\": " + titanUat.getId() + "}}")
                .exchange();
        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.results[0].environmentName").isEqualTo("DEV");
        assertThat(result).bodyJson().extractingPath("$.results[1].environmentName").isEqualTo("UAT");
        assertThat(result).bodyJson().extractingPath("$.results[1].projectId").isEqualTo(titan.getId().intValue());

        // Takımın testlerini kullanan proje silinemez.
        assertThat(mvc.delete().uri("/api/projects/{p}", titan.getId())).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void variablesAreNotPassedBetweenTests() {
        // 1. test accountId çeker; 2. test onu kullanır. Senaryoda geçerdi, takımda geçmemeli.
        long extract = createTest("""
                {"name": "Hesap çek", "method": "GET", "path": "/accounts",
                 "queryParams": [{"name": "region", "value": "{{region}}"}],
                 "extractions": [{"variable": "accountId", "source": "JSON_PATH", "expression": "$.id"}]}
                """);
        long use = createTest("""
                {"name": "Hesabı kullan", "method": "GET", "path": "/accounts",
                 "queryParams": [{"name": "id", "value": "{{accountId}}"}]}
                """);
        // accountId 1. testte çekiliyor ama 2. teste geçmediği için takımın dışarıdan istediği bir değişken.
        // Takım tek tıkla çalıştığı için bu değişkenlerin varsayılanı olmadan kaydedilemez.
        MvcTestResult rejected = save("{\"name\": \"Bağımsız\", \"testCaseIds\": [" + extract + ", " + use + "],"
                + " \"defaultVariables\": {\"region\": \"tr\"}}");
        assertThat(rejected).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(rejected).bodyJson().extractingPath("$.detail").asString().contains("accountId");

        MvcTestResult saved = save("{\"name\": \"Bağımsız\", \"testCaseIds\": [" + extract + ", " + use + "],"
                + " \"defaultVariables\": {\"region\": \"tr\", \"accountId\": \"ACC-GIRILEN\"}}");
        assertThat(saved).hasStatus(HttpStatus.CREATED);
        assertThat(saved).bodyJson().extractingPath("$.inputVariables").asArray().containsExactly("region", "accountId");

        // Varsayılanlar her teste ayrı ayrı verilir; 2. test 1. testin çektiği ACC-1'i değil varsayılanı kullanır.
        MvcTestResult result = run(idFrom(saved), "{}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.results[0].passed").isEqualTo(true);
        assertThat(result).bodyJson().extractingPath("$.results[0].exchange.url").asString().endsWith("/accounts?region=tr");
        assertThat(result).bodyJson().extractingPath("$.results[1].exchange.url").asString().endsWith("/accounts?id=ACC-GIRILEN");
    }

    @Test
    void defaultVariablesAreUsedUnlessOverridden() throws Exception {
        long use = createTest("""
                {"name": "Bölge hesapları", "method": "GET", "path": "/accounts",
                 "queryParams": [{"name": "region", "value": "{{region}}"}, {"name": "req", "value": "{{$uuid}}"}]}
                """);
        MvcTestResult saved = save("{\"name\": \"Varsayılanlı\", \"testCaseIds\": [" + use + "],"
                + " \"defaultVariables\": {\"region\": \"tr\"}}");
        assertThat(saved).hasStatus(HttpStatus.CREATED);
        // $uuid hazır değişken: istenmez.
        assertThat(saved).bodyJson().extractingPath("$.inputVariables").asArray().containsExactly("region");
        long suiteId = idFrom(saved);

        assertThat(run(suiteId, "{}")).bodyJson().extractingPath("$.results[0].exchange.url").asString()
                .contains("region=tr");
        assertThat(run(suiteId, "{\"region\": \"de\"}")).bodyJson().extractingPath("$.results[0].exchange.url").asString()
                .contains("region=de");

        // Sır varsayılan olarak saklanmaz.
        assertThat(save("{\"name\": \"Sırlı\", \"testCaseIds\": [" + use + "],"
                + " \"defaultVariables\": {\"apiKey\": \"x\"}}")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void createReorderListAndDelete() {
        long a = createTest("A", "/accounts", "200");
        long b = createTest("B", "/accounts", "200");
        long c = createTest("C", "/accounts", "200");
        long suiteId = createSuite("T1", a, b, c);

        // İlk ve son testin yeri değişiyor: veritabanındaki benzersizlik kuralı işlem sonunda denetlendiği
        // için ara güncellemelerde aynı testin iki satırda görünmesi hata vermemeli (bkz. V7__test_suite.sql).
        MvcTestResult updated = mvc.put().uri("/api/test-suites/{id}", suiteId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"T1 yeni\", \"testCaseIds\": [" + c + ", " + b + ", " + a + "]}")
                .exchange();
        assertThat(updated).hasStatusOk();
        assertThat(updated).bodyJson().extractingPath("$.testCases[0].testCaseName").isEqualTo("C");
        assertThat(updated).bodyJson().extractingPath("$.testCases[2].testCaseName").isEqualTo("A");
        assertThat(updated).bodyJson().extractingPath("$.testCases[2].position").isEqualTo(3);

        MvcTestResult list = mvc.get().uri("/api/test-suites").exchange();
        assertThat(list).bodyJson().extractingPath("$[0].name").isEqualTo("T1 yeni");
        assertThat(list).bodyJson().extractingPath("$[0].testCases[0].method").isEqualTo("GET");

        assertThat(mvc.delete().uri("/api/test-suites/{id}", suiteId)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/test-suites/{id}", suiteId)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void invalidSuitesAreRejected() {
        long a = createTest("A", "/accounts", "200");
        createSuite("T1", a);

        assertThat(save("{\"name\": \"Boş\", \"testCaseIds\": []}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("{\"name\": \"Null\", \"testCaseIds\": [null]}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("{\"name\": \"Tekrar\", \"testCaseIds\": [" + a + ", " + a + "]}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(save("{\"name\": \"T1\", \"testCaseIds\": [" + a + "]}")).hasStatus(HttpStatus.CONFLICT);
        assertThat(save("{\"name\": \"Yok\", \"testCaseIds\": [999999]}")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void testUsedInSuiteCannotBeDeleted() {
        long a = createTest("A", "/accounts", "200");
        long suiteId = createSuite("T1", a);

        assertThat(mvc.delete().uri("/api/projects/{p}/test-cases/{id}", payHub.getId(), a))
                .hasStatus(HttpStatus.CONFLICT);

        // Takım silinince test de, proje de silinebilir.
        assertThat(mvc.delete().uri("/api/test-suites/{id}", suiteId)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.delete().uri("/api/projects/{p}", payHub.getId())).hasStatus(HttpStatus.NO_CONTENT);
    }

    private long createTest(String name, String path, String expectedStatus) {
        return createTest("""
                {"name": "%s", "method": "GET", "path": "%s",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "%s"}]}
                """.formatted(name, path, expectedStatus));
    }

    private long createTest(String json) {
        return createTest(payHub, json);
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
        return mvc.post().uri("/api/test-suites")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    private long createSuite(String name, long... testCaseIds) {
        StringBuilder ids = new StringBuilder();
        for (long id : testCaseIds) {
            ids.append(ids.isEmpty() ? "" : ",").append(id);
        }
        MvcTestResult result = save("{\"name\": \"" + name + "\", \"testCaseIds\": [" + ids + "]}");
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult run(long suiteId, String variablesJson) {
        return mvc.post().uri("/api/test-suites/{id}/run", suiteId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environments\": {\"" + payHub.getId() + "\": " + dev.getId() + "}, \"variables\": "
                        + variablesJson + "}")
                .exchange();
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
