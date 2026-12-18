package com.demir.testhub.auth;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.audit.AuditEvent;
import com.demir.testhub.audit.AuditEventRepository;
import com.demir.testhub.member.ProjectMember;
import com.demir.testhub.member.ProjectMemberRepository;
import com.demir.testhub.access.ProjectRole;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.demir.testhub.token.ApiTokenRepository;
import com.demir.testhub.user.AppUserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Giriş akışı gerçek HTTP ile: çerezler, CSRF ve oturum MockMvc'de taklit edilir, burada gerçekten çalışır.
 * Browser sınıfı, çerezleri saklayan ve XSRF-TOKEN'ı başlıkta geri gönderen küçük bir tarayıcı gibidir.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class AuthFlowTests {

    @LocalServerPort
    private int port;
    @Autowired
    private AppUserRepository users;
    @Autowired
    private ApiTokenRepository tokens;
    @Autowired
    private ProjectRepository projects;
    @Autowired
    private ProjectMemberRepository members;
    @Autowired
    private AuditEventRepository auditEvents;

    // Her çalıştırmada rastgele; kaynak koda şifre yazılmaz.
    private final String password = "P-" + UUID.randomUUID();
    private final Browser admin = new Browser();

    @BeforeEach
    void setUp() throws Exception {
        tokens.deleteAll();
        users.deleteAll();
        projects.deleteAll();
        assertThat(admin.get("/api/auth/session").body()).contains("\"setupRequired\":true");
        assertThat(admin.post("/api/auth/setup", """
                {"username": "Patron", "displayName": "Patron", "password": "%s"}""".formatted(password)).statusCode())
                .isEqualTo(200);
    }

    @Test
    void setupWorksOnceAndOnlyFromThisComputer() throws Exception {
        assertThat(admin.get("/api/users").statusCode()).isEqualTo(200);
        Browser other = new Browser();
        assertThat(other.get("/api/auth/session").body()).contains("\"setupRequired\":false", "\"user\":null");
        String body = "{\"username\": \"ikinci\", \"displayName\": \"x\", \"password\": \"" + password + "\"}";
        assertThat(other.post("/api/auth/setup", body).statusCode()).isEqualTo(409);
        assertThat(other.post("/api/auth/setup", body, "X-Forwarded-For", "10.0.0.5").statusCode()).isEqualTo(403);
    }

    @Test
    void writesWithoutTheCsrfHeaderAreRejected() throws Exception {
        HttpResponse<String> response = admin.send("POST", "/api/projects", "{\"name\": \"CSRF\"}", false);
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(projects.count()).isZero();
        assertThat(admin.post("/api/projects", "{\"name\": \"CSRF\"}").statusCode()).isEqualTo(201);
    }

    @Test
    void newUsersMustChooseTheirOwnPasswordAndOldSessionsDie() throws Exception {
        createUser("ayse");
        Browser ayse = new Browser();
        Browser secondDevice = new Browser();
        assertThat(ayse.login("AYSE", password).body()).contains("\"mustChangePassword\":true");
        assertThat(secondDevice.login("ayse", password).statusCode()).isEqualTo(200);
        assertThat(ayse.get("/api/projects").statusCode()).isEqualTo(403);

        String change = "{\"currentPassword\": \"%s\", \"newPassword\": \"%s\"}";
        assertThat(ayse.post("/api/auth/password", change.formatted("yanlis-sifre-1", password + "x")).statusCode()).isEqualTo(400);
        assertThat(ayse.post("/api/auth/password", change.formatted(password, "kisa")).statusCode()).isEqualTo(400);
        assertThat(ayse.post("/api/auth/password", change.formatted(password, password + "x")).statusCode()).isEqualTo(200);

        assertThat(ayse.get("/api/projects").statusCode()).isEqualTo(200);
        assertThat(secondDevice.get("/api/projects").statusCode()).isEqualTo(401);
        assertThat(ayse.post("/api/auth/logout", null).statusCode()).isEqualTo(204);
        assertThat(ayse.get("/api/projects").statusCode()).isEqualTo(401);
    }

    @Test
    void disabledUsersLoseTheirOpenSessionAndTheLastAdminStays() throws Exception {
        long id = createUser("veli");
        Browser veli = new Browser();
        veli.login("veli", password);
        String update = "{\"displayName\": \"x\", \"admin\": %s, \"enabled\": %s}";
        assertThat(admin.send("PUT", "/api/users/" + id, update.formatted(false, false), true).statusCode()).isEqualTo(200);
        assertThat(veli.get("/api/auth/session").body()).contains("\"user\":null");
        assertThat(new Browser().login("veli", password).statusCode()).isEqualTo(401);

        long patron = users.findByUsername("patron").orElseThrow().getId();
        assertThat(admin.send("PUT", "/api/users/" + patron, update.formatted(false, true), true).statusCode()).isEqualTo(409);
    }

    @Test
    void wrongPasswordsAreAuditedAndSlowedDown() throws Exception {
        createUser("hedef");
        Browser attacker = new Browser();
        HttpResponse<String> unknown = attacker.login("gizli-sifrem-burada", "yanlis");
        HttpResponse<String> wrong = attacker.login("hedef", "yanlis");
        // İki yanıt da aynı: kullanıcının var olup olmadığı anlaşılmaz.
        assertThat(unknown.statusCode()).isEqualTo(401);
        assertThat(JsonPath.<String>read(wrong.body(), "$.detail")).isEqualTo(JsonPath.read(unknown.body(), "$.detail"));
        assertThat(auditEvents.findAll()).extracting(AuditEvent::getTargetName).doesNotContain("gizli-sifrem-burada");

        for (int i = 1; i < LoginThrottle.MAX_ATTEMPTS; i++) {
            assertThat(attacker.login("hedef", "yanlis").statusCode()).isEqualTo(401);
        }
        assertThat(attacker.login("hedef", password).statusCode()).isEqualTo(429);
    }

    @Test
    void tokensCanOnlyViewAndRun() throws Exception {
        Project payHub = projects.save(new Project("PayHub", null));
        projects.save(new Project("Titan", null));
        long id = createUser("ci-bot");
        members.save(new ProjectMember(payHub.getId(), id, ProjectRole.ADMIN));
        Browser ci = new Browser();
        ci.login("ci-bot", password);
        ci.post("/api/auth/password", "{\"currentPassword\": \"%s\", \"newPassword\": \"%s\"}".formatted(password, password + "y"));
        String created = ci.post("/api/tokens", "{\"name\": \"gitlab\", \"days\": 30}").body();
        String token = JsonPath.read(created, "$.token");
        assertThat(ci.get("/api/tokens").body()).contains("gitlab").doesNotContain(token);
        assertThat(tokens.findAll().getFirst().getHint()).isEqualTo(token.substring(token.length() - 4));

        // Çerezsiz ve CSRF başlıksız, yalnızca anahtarla.
        String projectPath = "/api/projects/" + payHub.getId();
        assertThat(withToken("GET", "/api/projects", token).body()).contains("PayHub").doesNotContain("Titan");
        assertThat(withToken("PUT", projectPath, token).statusCode()).isEqualTo(403);
        assertThat(withToken("GET", projectPath + "/members", token).statusCode()).isEqualTo(403);
        assertThat(withToken("GET", "/api/tokens", token).statusCode()).isEqualTo(403);
        // Çalıştırmaya yetkisi var: 403 değil, "test bulunamadı".
        assertThat(withToken("POST", projectPath + "/test-cases/999/run", token).statusCode()).isEqualTo(404);
        assertThat(withToken("GET", "/api/projects", token + "x").statusCode()).isEqualTo(401);

        // Yönetici şifreyi sıfırlayınca anahtarlar da ölür.
        assertThat(admin.post("/api/users/" + id + "/password", "{\"password\": \"" + password + "z\"}").statusCode()).isEqualTo(200);
        assertThat(withToken("GET", "/api/projects", token).statusCode()).isEqualTo(401);
    }

    // --- yardımcılar ---

    private long createUser(String username) throws Exception {
        HttpResponse<String> response = admin.post("/api/users",
                "{\"username\": \"%s\", \"displayName\": \"x\", \"password\": \"%s\", \"admin\": false}".formatted(username, password));
        assertThat(response.statusCode()).isEqualTo(201);
        return ((Number) JsonPath.read(response.body(), "$.id")).longValue();
    }

    private HttpResponse<String> withToken(String method, String path, String token) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(uri(path))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .method(method, method.equals("GET") ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString("{\"name\": \"x\", \"environmentId\": 1}")).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private class Browser {

        private final CookieManager cookies = new CookieManager();
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

        HttpResponse<String> get(String path) throws Exception {
            return send("GET", path, null, false);
        }

        HttpResponse<String> post(String path, String json, String... headers) throws Exception {
            return send("POST", path, json, true, headers);
        }

        HttpResponse<String> login(String username, String password) throws Exception {
            get("/api/auth/session");
            return post("/api/auth/login",
                    "{\"username\": \"" + username + "\", \"password\": \"" + password + "\"}");
        }

        HttpResponse<String> send(String method, String path, String json, boolean csrf, String... headers) throws Exception {
            HttpRequest.Builder request = HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json")
                    .method(method, json == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(json));
            if (csrf) {
                cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("XSRF-TOKEN"))
                        .map(HttpCookie::getValue).findFirst().ifPresent(v -> request.header("X-XSRF-TOKEN", v));
            }
            if (headers.length > 0) {
                request.headers(headers);
            }
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
