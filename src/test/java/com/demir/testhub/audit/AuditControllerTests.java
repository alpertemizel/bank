package com.demir.testhub.audit;

import com.demir.testhub.TestUsers;
import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.project.ProjectRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Denetim kaydı uçtan uca: yapılandırma değişiklikleri, çalıştırmalar ve Explorer istekleri kayda geçiyor mu,
 * sırlar kayda sızıyor mu, kayıtlar proje silinince kalıyor mu, veritabanı değiştirmeye izin veriyor mu?
 *
 * audit_event tabloda testler arasında temizlenmez (silme trigger'la yasak); bu yüzden her test kendi
 * yeni projesinin kayıtlarına (?projectId=...) bakar. Proje adları benzersiz olsun diye System.nanoTime().
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuditControllerTests {

    private static HttpServer server;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final JdbcTemplate jdbc;

    private long projectId;

    @Autowired
    AuditControllerTests(MockMvcTester mvc, ProjectRepository projectRepository, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.jdbc = jdbc;
    }

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/accounts", exchange -> {
            byte[] bytes = "{\"id\": \"ACC-1\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @BeforeEach
    void setUp() {
        projectRepository.deleteAll();
        projectId = idFrom(postJson("/api/projects", "{\"name\": \"PayHub-" + System.nanoTime() + "\"}"));
    }

    @Test
    void configurationChangesAreRecordedNewestFirst() {
        long envId = createEnvironment("dev", "http://127.0.0.1:1");
        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}", projectId, envId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"DEV\", \"baseUrl\": \"http://127.0.0.1:2/\"}"))
                .hasStatusOk();
        assertThat(mvc.delete().uri("/api/projects/{p}/environments/{id}", projectId, envId))
                .hasStatus(HttpStatus.NO_CONTENT);

        MvcTestResult list = audit();
        assertThat(list).hasStatusOk();
        // Proje oluşturma + ortam oluştur/güncelle/sil = 4 olay, en yeni önce.
        assertThat(list).bodyJson().extractingPath("$.totalElements").isEqualTo(4);
        assertThat(list).bodyJson().extractingPath("$.items[0].action").isEqualTo("DELETE");
        assertThat(list).bodyJson().extractingPath("$.items[0].targetType").isEqualTo("ENVIRONMENT");
        assertThat(list).bodyJson().extractingPath("$.items[0].targetName").isEqualTo("DEV");
        assertThat(list).bodyJson().extractingPath("$.items[1].action").isEqualTo("UPDATE");
        // Adres değişikliği eski → yeni olarak görünür; ad aynı kaldığı için yazılmaz.
        assertThat(list).bodyJson().extractingPath("$.items[1].details")
                .isEqualTo("Adres: http://127.0.0.1:1 → http://127.0.0.1:2");
        assertThat(list).bodyJson().extractingPath("$.items[2].action").isEqualTo("CREATE");
        assertThat(list).bodyJson().extractingPath("$.items[3].targetType").isEqualTo("PROJECT");
        assertThat(list).bodyJson().extractingPath("$.items[3].actor").isEqualTo(TestUsers.ADMIN);
    }

    @Test
    void credentialSecretNeverReachesTheAuditLog() throws Exception {
        long envId = createEnvironment("DEV", "http://127.0.0.1:1");
        String secret = "super-secret-token-value-qzxw";
        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}/credential", projectId, envId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authType\": \"BEARER\", \"secret\": \"" + secret + "\"}"))
                .hasStatusOk();

        MvcTestResult list = audit();
        assertThat(list).bodyJson().extractingPath("$.items[0].action").isEqualTo("CREDENTIAL_SET");
        assertThat(list).bodyJson().extractingPath("$.items[0].details").isEqualTo("Tür: BEARER; sır değiştirildi");
        // Ne sırrın kendisi ne de maskeli halinin son 4 karakteri kayıtta var. Son 4 karakter harf: proje adındaki
        // nanoTime sayısıyla tesadüfen eşleşmesin.
        assertThat(list.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain(secret).doesNotContain("qzxw");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM audit_event WHERE details LIKE '%qzxw%' OR target_name LIKE '%qzxw%'",
                Integer.class)).isZero();
    }

    @Test
    void failedOperationsAreNotRecorded() {
        createEnvironment("DEV", "http://127.0.0.1:1");
        // Aynı isim → 409; transaction geri alınır, denetim satırı da onunla birlikte.
        assertThat(mvc.post().uri("/api/projects/{p}/environments", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"DEV\", \"baseUrl\": \"http://127.0.0.1:1\"}"))
                .hasStatus(HttpStatus.CONFLICT);

        assertThat(audit()).bodyJson().extractingPath("$.totalElements").isEqualTo(2);
    }

    @Test
    void runsAndExplorerRequestsAreRecordedWithMaskedCardData() {
        long envId = createEnvironment("DEV", "http://127.0.0.1:" + server.getAddress().getPort());
        long testId = idFrom(postJson("/api/projects/" + projectId + "/test-cases", """
                {"name": "Hesaplar", "method": "GET", "path": "/accounts",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                """));
        assertThat(mvc.post().uri("/api/projects/{p}/test-cases/{id}/run", projectId, testId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"environmentId\": " + envId + "}"))
                .hasStatusOk();
        // Sorgu parametresinde (sentetik) kart numarası: kayda maskeli geçmeli.
        assertThat(mvc.post().uri("/api/projects/{p}/explorer/send", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"environmentId": %d, "method": "GET", "path": "/accounts",
                         "queryParams": [{"name": "pan", "value": "4111111111111111"}]}
                        """.formatted(envId)))
                .hasStatusOk();

        MvcTestResult list = audit();
        assertThat(list).bodyJson().extractingPath("$.items[0].action").isEqualTo("SEND");
        assertThat(list).bodyJson().extractingPath("$.items[0].targetType").isEqualTo("EXPLORER_REQUEST");
        assertThat(list).bodyJson().extractingPath("$.items[0].targetName").isEqualTo("GET /accounts");
        assertThat(list).bodyJson().extractingPath("$.items[0].details").asString()
                .contains("Ortam: DEV")
                .contains("************1111")
                .doesNotContain("4111111111111111")
                .endsWith("→ 200");
        assertThat(list).bodyJson().extractingPath("$.items[1].action").isEqualTo("RUN");
        assertThat(list).bodyJson().extractingPath("$.items[1].targetType").isEqualTo("TEST_CASE");
        assertThat(list).bodyJson().extractingPath("$.items[1].targetId").isEqualTo((int) testId);
        assertThat(list).bodyJson().extractingPath("$.items[1].details").asString()
                .startsWith("Ortam: DEV; GEÇTİ (1/1); çalıştırma #");
    }

    @Test
    void eventsSurviveProjectDeletion() {
        assertThat(mvc.delete().uri("/api/projects/{id}", projectId)).hasStatus(HttpStatus.NO_CONTENT);

        MvcTestResult list = audit();
        assertThat(list).hasStatusOk();
        assertThat(list).bodyJson().extractingPath("$.totalElements").isEqualTo(2);
        assertThat(list).bodyJson().extractingPath("$.items[0].action").isEqualTo("DELETE");
        assertThat(list).bodyJson().extractingPath("$.items[0].targetType").isEqualTo("PROJECT");
    }

    @Test
    void databaseRejectsChangingOrDeletingEvents() {
        // Uygulamayı atlayıp doğrudan SQL ile bile kayıt değiştirilemez/silinemez (V9'daki trigger).
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_event SET actor = 'hacker' WHERE project_id = ?", projectId))
                .hasMessageContaining("değiştirilemez");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_event WHERE project_id = ?", projectId))
                .hasMessageContaining("silinemez");
    }

    @Test
    void invalidPagingIsRejected() {
        assertThat(mvc.get().uri("/api/audit-events?size=0")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/api/audit-events?page=-1")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/api/audit-events?size=201")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    private MvcTestResult audit() {
        return mvc.get().uri("/api/audit-events?projectId={p}", projectId).exchange();
    }

    private long createEnvironment(String name, String baseUrl) {
        return idFrom(postJson("/api/projects/" + projectId + "/environments",
                "{\"name\": \"" + name + "\", \"baseUrl\": \"" + baseUrl + "\"}"));
    }

    private MvcTestResult postJson(String uri, String json) {
        MvcTestResult result = mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(json).exchange();
        assertThat(result).hasStatus(HttpStatus.CREATED);
        return result;
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
