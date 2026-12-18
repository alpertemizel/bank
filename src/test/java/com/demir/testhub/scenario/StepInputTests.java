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
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Faz 7 adım girdisi eşlemesi (StepInput): testin {{hesapNo}} gibi değişkenine senaryo adımında
 * "{{steps.pay.paymentId}}" ya da "{{data.tutar}}" bağlanır. Hedef 127.0.0.1'de küçük bir sahte servis
 * (diğer senaryo testleriyle aynı ayarlar: Spring aynı uygulama bağlamını yeniden kullanır).
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StepInputTests {

    private static HttpServer server;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final ScenarioRepository scenarioRepository;
    private final DatasetRepository datasetRepository;

    private Project bank;
    private Environment dev;

    @Autowired
    StepInputTests(MockMvcTester mvc, ProjectRepository projectRepository, EnvironmentRepository environmentRepository,
                   ScenarioRepository scenarioRepository, DatasetRepository datasetRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.scenarioRepository = scenarioRepository;
        this.datasetRepository = datasetRepository;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/payments", exchange -> respond(exchange, 201, "{\"id\": \"PAY-9\"}"));
        // Gönderilen gövdeyi aynen geri yollar: hangi değerin (ve türün) gittiği yanıtta görünür.
        server.createContext("/echo", exchange -> {
            try (InputStream in = exchange.getRequestBody()) {
                respond(exchange, 200, new String(in.readAllBytes(), StandardCharsets.UTF_8));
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

    // Testin {{hesapNo}}'su önceki adımın çıktısından, {{miktar}}'ı veri setinden gelir. Tek başına bir değişken olan
    // eşleme türünü korur: tutar gövdeye sayı olarak (tırnaksız) yazılır.
    @Test
    void inputsFeedTheTestFromEarlierStepsAndTheDataset() {
        long datasetId = createDataset();
        long pay = createPayment();
        long echo = createEcho();
        long scenarioId = createScenario("""
                {"name": "Eşlemeli", "datasetId": %d, "steps": [
                  {"testCaseId": %d, "key": "pay"},
                  {"testCaseId": %d, "key": "echo", "inputs": [
                    {"name": "hesapNo", "value": "{{steps.pay.paymentId}}"},
                    {"name": "miktar", "value": " {{data.tutar}} "},
                    {"name": "aciklama", "value": "Ref-{{run.iteration}}"}]}]}
                """.formatted(datasetId, pay, echo));

        MvcTestResult scenario = mvc.get().uri("/api/scenarios/{id}", scenarioId).exchange();
        assertThat(scenario).bodyJson().extractingPath("$.steps[1].inputs[0].name").isEqualTo("hesapNo");
        assertThat(scenario).bodyJson().extractingPath("$.steps[1].inputs[1].value").isEqualTo("{{data.tutar}}");
        // Eşlenen değişkenler dışarıdan istenmez; eşlemenin kullandığı sütun veri setinden istenir.
        assertThat(scenario).bodyJson().extractingPath("$.inputVariables").asArray().isEmpty();
        assertThat(scenario).bodyJson().extractingPath("$.dataColumns").asArray().containsExactly("tutar");

        MvcTestResult result = run(scenarioId);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(true);
        String step = "$.iterations[0].steps[1]";
        assertThat(result).bodyJson().extractingPath(step + ".variables[0].name").isEqualTo("hesapNo");
        assertThat(result).bodyJson().extractingPath(step + ".variables[0].value").isEqualTo("PAY-9");
        assertThat(result).bodyJson().extractingPath(step + ".variables[2].value").isEqualTo("Ref-1");
        assertThat(result).bodyJson().extractingPath(step + ".result.exchange.body").asString()
                .contains("\"hesap\": \"PAY-9\"")
                .contains("\"tutar\": 250")
                .contains("\"not\": \"Ref-1\"");
    }

    // Eşleme yalnızca kendi adımında geçerli: aynı test eşlemesiz ikinci kez kullanılınca {{hesapNo}} dışarıdan istenir.
    @Test
    void inputsAreOnlyVisibleInTheirOwnStep() {
        long pay = createPayment();
        long echo = createEcho();

        assertBadRequest(save("""
                {"name": "S", "steps": [
                  {"testCaseId": %d, "key": "pay"},
                  {"testCaseId": %d, "key": "e1", "inputs": [{"name": "hesapNo", "value": "{{steps.pay.paymentId}}"},
                    {"name": "miktar", "value": "1"}, {"name": "aciklama", "value": "x"}]},
                  {"testCaseId": %d, "key": "e2", "inputs": [{"name": "miktar", "value": "1"},
                    {"name": "aciklama", "value": "x"}]}]}
                """.formatted(pay, echo, echo)), "Senaryonun istediği değişkenlere varsayılan değer girin: hesapNo");
    }

    // Kaynak adım koşulu yüzünden çalışmadıysa girdi hesaplanamaz: istek gönderilmez, adım kalır.
    @Test
    void missingInputValueFailsTheStepWithoutSendingTheRequest() {
        long pay = createPayment();
        long echo = createEcho();
        long scenarioId = createScenario("""
                {"name": "Eksik girdi", "steps": [
                  {"testCaseId": %d, "key": "pay", "condition": "1 == 2"},
                  {"testCaseId": %d, "key": "echo", "inputs": [
                    {"name": "hesapNo", "value": "{{steps.pay.paymentId}}"},
                    {"name": "miktar", "value": "1"}, {"name": "aciklama", "value": "x"}]}]}
                """.formatted(pay, echo));

        MvcTestResult result = run(scenarioId);

        assertThat(result).bodyJson().extractingPath("$.passed").isEqualTo(false);
        assertThat(result).bodyJson().extractingPath("$.steps[1].status").isEqualTo("FAILED");
        assertThat(result).bodyJson().extractingPath("$.steps[1].result").isNull();
        assertThat(result).bodyJson().extractingPath("$.steps[1].message").isEqualTo(
                "Girdi hesaplanamadı: hesapNo: tanımsız değişken: steps.pay.paymentId; istek gönderilmedi.");
    }

    @Test
    void inputsAreValidatedOnSave() {
        long pay = createPayment();
        long echo = createEcho();
        String step = "{\"testCaseId\": " + echo + ", \"key\": \"echo\", \"inputs\": [%s]}";
        String ok = "{\"name\": \"miktar\", \"value\": \"1\"}, {\"name\": \"aciklama\", \"value\": \"x\"}, ";

        // Testin kullanmadığı ad: büyük olasılıkla yazım hatası.
        assertBadRequest(saveWithPay(pay, step.formatted(ok + "{\"name\": \"hesapNO\", \"value\": \"1\"}")),
                "testi {{hesapNO}} değişkenini kullanmıyor. Testin girdileri: hesapNo, miktar, aciklama.");
        assertBadRequest(saveWithPay(pay, step.formatted(ok + "{\"name\": \"hesapNo\", \"value\": \" \"}")),
                "'hesapNo' girdisinin değeri boş");
        assertBadRequest(saveWithPay(pay, step.formatted(ok + "{\"name\": \"hesapNo\", \"value\": \"{{env.hesap}}\"}")),
                "{{env.hesap}} burada kullanılamaz");
        assertBadRequest(saveWithPay(pay, step.formatted(ok + "{\"name\": \"hesapNo\", \"value\": \"{{foo.bar}}\"}")),
                "bilinmeyen kapsam 'foo'");
        assertBadRequest(saveWithPay(pay, step.formatted(ok + "{\"name\": \"hesapNo\", \"value\": \"1\"}, "
                + "{\"name\": \"hesapNo\", \"value\": \"2\"}")), "'hesapNo' girdisi iki kez eşlenmiş");
        // Girdi istekten önce hesaplanır: adımın kendi çıktısını göremez.
        assertBadRequest(saveWithPay(pay, step.formatted(ok
                        + "{\"name\": \"hesapNo\", \"value\": \"{{steps.echo.httpStatus}}\"}")),
                "'echo' adımı bu adımın kendisi çalışıyor");
        assertBadRequest(saveWithPay(pay, step.formatted(ok
                        + "{\"name\": \"hesapNo\", \"value\": \"{{steps.pay.yok}}\"}")),
                "'pay' adımının testi ('Ödeme oluştur') 'yok' değişkenini yanıttan çekmiyor");
        // Eşleme değerindeki düz değişken dışarıdan istenir: varsayılanı olmalı.
        assertBadRequest(saveWithPay(pay, step.formatted(ok + "{\"name\": \"hesapNo\", \"value\": \"{{musteri}}\"}")),
                "Senaryonun istediği değişkenlere varsayılan değer girin: musteri");
    }

    private static void assertBadRequest(MvcTestResult result, String message) {
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains(message);
    }

    private long createPayment() {
        return createTest("""
                {"name": "Ödeme oluştur", "method": "POST", "path": "/payments", "body": "{}",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "201"}],
                 "extractions": [{"variable": "paymentId", "source": "JSON_PATH", "expression": "$.id"}]}
                """);
    }

    // Gövdesinde üç değişken kullanan test; doğrulaması gelen hesap numarasını kontrol eder.
    private long createEcho() {
        return createTest("""
                {"name": "Yankı", "method": "POST", "path": "/echo",
                 "body": "{\\"hesap\\": \\"{{hesapNo}}\\", \\"tutar\\": \\"{{miktar}}\\", \\"not\\": \\"{{aciklama}}\\"}",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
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

    private long createDataset() {
        MvcTestResult result = mvc.post().uri("/api/datasets")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Tutarlar\", \"columns\": [\"tutar\"], \"rows\": [{\"tutar\": \"250\"}], "
                        + "\"columnTypes\": {\"tutar\": \"NUMBER\"}}")
                .exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return idFrom(result);
    }

    private MvcTestResult save(String json) {
        return mvc.post().uri("/api/scenarios").contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private MvcTestResult saveWithPay(long pay, String step) {
        return save("{\"name\": \"S\", \"steps\": [{\"testCaseId\": " + pay + ", \"key\": \"pay\"}, " + step + "]}");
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
