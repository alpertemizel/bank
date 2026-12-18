package com.demir.testhub.access;

import com.demir.testhub.TestUsers;
import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentRepository;
import com.demir.testhub.history.RunRecordRepository;
import com.demir.testhub.member.ProjectMember;
import com.demir.testhub.member.ProjectMemberRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.demir.testhub.scenario.ScenarioRepository;
import com.demir.testhub.schedule.RunScheduleRepository;
import com.demir.testhub.suite.TestSuiteRepository;
import com.demir.testhub.user.AppUser;
import com.demir.testhub.user.AppUserRepository;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;

/**
 * Kim neyi yapabilir? İki API var: PayHub ve Titan. Roller yalnızca PayHub'da; "ikisinde de editör" hariç kimse
 * Titan'ı göremez.
 */
@SpringBootTest(properties = {
        "testhub.outbound.allowed-hosts=127.0.0.1",
        "testhub.outbound.allow-loopback=true"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AccessTests {

    private static HttpServer server;

    @Autowired
    private MockMvcTester mvc;
    @Autowired
    private ProjectRepository projects;
    @Autowired
    private EnvironmentRepository environments;
    @Autowired
    private ProjectMemberRepository members;
    @Autowired
    private AppUserRepository users;
    @Autowired
    private RunRecordRepository runs;
    @Autowired
    private ScenarioRepository scenarios;
    @Autowired
    private TestSuiteRepository suites;
    @Autowired
    private RunScheduleRepository schedules;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private long payHub;
    private long titan;
    private long payHubEnv;
    private long titanEnv;
    private long payHubTest;
    private long titanTest;
    private AppUser admin;
    private AppUser viewer;
    private AppUser editor;
    private AppUser manager;
    private AppUser editorOfBoth;
    private AppUser outsider;

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, 2);
            try (var out = exchange.getResponseBody()) {
                out.write("{}".getBytes(StandardCharsets.UTF_8));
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
        schedules.deleteAll();
        scenarios.deleteAll();
        suites.deleteAll();
        runs.deleteAll();
        projects.deleteAll();
        Project a = projects.save(new Project("PayHub", null));
        Project b = projects.save(new Project("Titan", null));
        payHub = a.getId();
        titan = b.getId();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        payHubEnv = environments.save(new Environment(a, "DEV", url)).getId();
        titanEnv = environments.save(new Environment(b, "DEV", url)).getId();
        admin = TestUsers.find(users, TestUsers.ADMIN, true);
        viewer = member("izleyici", ProjectRole.VIEWER);
        editor = member("editor", ProjectRole.EDITOR);
        manager = member("yonetici", ProjectRole.ADMIN);
        editorOfBoth = member("ikisinde-editor", ProjectRole.EDITOR);
        members.save(new ProjectMember(titan, editorOfBoth.getId(), ProjectRole.EDITOR));
        outsider = TestUsers.find(users, "disaridan", false);
        payHubTest = createTest(payHub);
        titanTest = createTest(titan);
    }

    @Test
    void everyEndpointDeclaresItsAccessRule() {
        List<String> missing = mappings.getHandlerMethods().values().stream()
                .filter(m -> m.getBeanType().getPackageName().startsWith("com.demir.testhub"))
                .filter(m -> AccessInterceptor.ruleOf(m) == null)
                .map(Object::toString).toList();
        assertThat(missing).as("Yetki anotasyonu olmayan uçlar").isEmpty();
    }

    @Test
    void anonymousRequestsAreRejected() {
        assertThat(mvc.get().uri("/api/projects").with(anonymous()).exchange()).hasStatus(401);
        assertThat(mvc.get().uri("/actuator/info").with(anonymous()).exchange()).hasStatus(401);
        assertThat(mvc.get().uri("/actuator/health").with(anonymous()).exchange()).hasStatusOk();
    }

    @Test
    void rolesInOneApi() {
        String p = "/api/projects/" + payHub;
        String test = p + "/test-cases/" + payHubTest;
        String env = p + "/environments";
        String newTest = testJson("Yeni");
        String newEnv = "{\"name\": \"UAT\", \"baseUrl\": \"http://127.0.0.1:1\"}";
        String run = "{\"environmentId\": " + payHubEnv + "}";

        // Sırasıyla: dışarıdan, izleyici, editör, yönetici
        expect(HttpMethod.GET, test, null, 404, 200, 200, 200);
        expect(HttpMethod.POST, test + "/run", run, 404, 403, 200, 200);
        expect(HttpMethod.PUT, test, newTest, 404, 403, 200, 200);
        expect(HttpMethod.POST, p + "/explorer/send", "{}", 404, 403, 400, 400);
        expect(HttpMethod.GET, env, null, 404, 200, 200, 200);
        expect(HttpMethod.POST, env, newEnv, 404, 403, 403, 201);
        expect(HttpMethod.DELETE, env + "/" + payHubEnv + "/credential", null, 404, 403, 403, 204);
        expect(HttpMethod.PUT, env + "/" + payHubEnv + "/variables", "{}", 404, 403, 403, 400);
        expect(HttpMethod.GET, p + "/members", null, 404, 403, 403, 200);
        expect(HttpMethod.GET, "/api/audit-events?projectId=" + payHub, null, 404, 403, 403, 200);
        expect(HttpMethod.GET, "/api/audit-events", null, 403, 403, 403, 403);
        expect(HttpMethod.GET, "/api/users", null, 403, 403, 403, 403);
        expect(HttpMethod.POST, "/api/projects", "{\"name\": \"X\"}", 403, 403, 403, 403);
        expect(HttpMethod.DELETE, p, null, 403, 403, 403, 403);
        // Bir API'deki rol diğerine geçmez.
        expect(HttpMethod.GET, "/api/projects/" + titan, null, 404, 404, 404, 404);
    }

    @Test
    void numbersInOtherNotationsDoNotBypassTheCheck() {
        assertThat(call(editor, HttpMethod.GET, "/api/projects/0x" + Long.toHexString(titan), null)).hasStatus(400);
    }

    @Test
    void thingsThatTouchSeveralApisNeedAccessToAllOfThem() {
        long mixed = create("/api/scenarios", scenarioJson("Ortak", payHubTest, titanTest));
        long own = create("/api/scenarios", scenarioJson("PayHub akışı", payHubTest));
        long suite = create("/api/test-suites", suiteJson("Ortak set", payHubTest, titanTest));
        long schedule = create("/api/schedules", scheduleJson("Gece", mixed));

        assertThat(names(editor, "/api/scenarios")).containsExactly("PayHub akışı");
        assertThat(names(editorOfBoth, "/api/scenarios")).containsExactly("Ortak", "PayHub akışı");
        assertThat(names(editor, "/api/test-suites")).isEmpty();
        assertThat(names(editor, "/api/schedules")).isEmpty();
        assertThat(names(editorOfBoth, "/api/schedules")).containsExactly("Gece");
        assertThat(names(outsider, "/api/projects")).isEmpty();
        assertThat(names(editor, "/api/projects")).containsExactly("PayHub");

        for (String path : List.of("/api/scenarios/" + mixed, "/api/test-suites/" + suite, "/api/schedules/" + schedule)) {
            assertThat(call(editor, HttpMethod.GET, path, null)).hasStatus(404);
            assertThat(call(editor, HttpMethod.DELETE, path, null)).hasStatus(404);
        }
        assertThat(call(editor, HttpMethod.POST, "/api/scenarios/" + mixed + "/run", bothEnvironments())).hasStatus(404);

        // Kendi senaryosuna, yetkisi olmayan bir API'nin testini de ekleyemez; öyle bir hedefi zamanlayamaz.
        assertThat(call(editor, HttpMethod.PUT, "/api/scenarios/" + own, scenarioJson("PayHub akışı", titanTest)))
                .hasStatus(404);
        assertThat(call(editor, HttpMethod.POST, "/api/test-suites", suiteJson("Sızma", titanTest))).hasStatus(404);
        assertThat(call(editor, HttpMethod.POST, "/api/schedules", scheduleJson("Sızma", mixed))).hasStatus(404);
        assertThat(call(viewer, HttpMethod.POST, "/api/scenarios", scenarioJson("Yeni", payHubTest))).hasStatus(403);
        assertThat(call(editor, HttpMethod.POST, "/api/scenarios", scenarioJson("Yeni", payHubTest))).hasStatus(201);
    }

    @Test
    void runsAndDashboardShowOnlyWhatTheUserMaySee() {
        long mixed = create("/api/scenarios", scenarioJson("Ortak", payHubTest, titanTest));
        long own = create("/api/scenarios", scenarioJson("PayHub akışı", payHubTest));
        assertThat(call(admin, HttpMethod.POST, "/api/scenarios/" + mixed + "/run", bothEnvironments())).hasStatusOk();
        assertThat(call(admin, HttpMethod.POST, "/api/scenarios/" + own + "/run",
                "{\"environments\": {\"" + payHub + "\": " + payHubEnv + "}}")).hasStatusOk();

        String all = body(call(editorOfBoth, HttpMethod.GET, "/api/runs", null));
        List<Integer> ids = JsonPath.read(all, "$.items[*].id");
        assertThat(ids).hasSize(2);
        int mixedRun = ids.getLast();

        String seen = body(call(viewer, HttpMethod.GET, "/api/runs", null));
        assertThat(JsonPath.<Integer>read(seen, "$.totalElements")).isEqualTo(1);
        assertThat(JsonPath.<String>read(seen, "$.items[0].targetName")).isEqualTo("PayHub akışı");
        assertThat(JsonPath.<Integer>read(body(call(outsider, HttpMethod.GET, "/api/runs", null)), "$.totalElements")).isZero();
        for (String path : List.of("", "/snapshot", "/junit")) {
            assertThat(call(viewer, HttpMethod.GET, "/api/runs/" + mixedRun + path, null)).hasStatus(404);
        }
        assertThat(call(editor, HttpMethod.POST, "/api/runs/" + mixedRun + "/rerun", null)).hasStatus(404);
        assertThat(call(viewer, HttpMethod.POST, "/api/runs/" + ids.getFirst() + "/rerun", null)).hasStatus(403);
        assertThat(call(viewer, HttpMethod.GET, "/api/runs?projectId=" + titan, null)).hasStatus(404);

        String dashboard = body(call(viewer, HttpMethod.GET, "/api/dashboard", null));
        assertThat(JsonPath.<Integer>read(dashboard, "$.summary.totalRuns")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(dashboard, "$.tests.total")).isEqualTo(1);
        assertThat(JsonPath.<List<String>>read(dashboard, "$.targets[*].name")).containsExactly("PayHub akışı");
        assertThat(JsonPath.<Integer>read(body(call(admin, HttpMethod.GET, "/api/dashboard", null)), "$.summary.totalRuns"))
                .isEqualTo(2);
        assertThat(call(viewer, HttpMethod.GET, "/api/dashboard?projectId=" + titan, null)).hasStatus(404);
    }

    @Test
    void rerunChecksTheCurrentDefinitionToo() {
        long scenario = create("/api/scenarios", scenarioJson("Büyüyen", payHubTest));
        assertThat(call(editor, HttpMethod.POST, "/api/scenarios/" + scenario + "/run",
                "{\"environments\": {\"" + payHub + "\": " + payHubEnv + "}}")).hasStatusOk();
        int run = JsonPath.read(body(call(editor, HttpMethod.GET, "/api/runs", null)), "$.items[0].id");
        // Sonradan Titan eklendi: editör eski çalıştırmayı görür ama tekrarıyla Titan'a istek attıramaz.
        assertThat(call(admin, HttpMethod.PUT, "/api/scenarios/" + scenario, scenarioJson("Büyüyen", payHubTest, titanTest)))
                .hasStatusOk();

        assertThat(call(editor, HttpMethod.GET, "/api/runs/" + run, null)).hasStatusOk();
        assertThat(call(editor, HttpMethod.POST, "/api/runs/" + run + "/rerun", null)).hasStatus(404);
    }

    @Test
    void sharedDatasetsNeedAccessToTheScenariosThatUseThem() {
        String dataset = "{\"name\": \"%s\", \"columns\": [\"tutar\"], \"rows\": [{\"tutar\": \"1\"}]}";
        long free = create("/api/datasets", dataset.formatted("Serbest"));
        long used = create("/api/datasets", dataset.formatted("Titan verisi"));
        create("/api/scenarios", scenarioJson("Titan akışı", titanTest).replaceFirst("\\{", "{\"datasetId\": " + used + ", "));

        assertThat(call(outsider, HttpMethod.GET, "/api/datasets", null)).hasStatus(403);
        assertThat(call(viewer, HttpMethod.DELETE, "/api/datasets/" + free, null)).hasStatus(403);
        assertThat(call(editor, HttpMethod.PUT, "/api/datasets/" + used, dataset.formatted("Bozuldu"))).hasStatus(404);
        assertThat(call(editor, HttpMethod.DELETE, "/api/datasets/" + free, null)).hasStatus(204);
        scenarios.deleteAll();
        assertThat(call(admin, HttpMethod.DELETE, "/api/datasets/" + used, null)).hasStatus(204);
    }

    @Test
    void managersAssignRolesAndTheAuditLogNamesThem() {
        String members = "/api/projects/" + payHub + "/members";
        assertThat(call(manager, HttpMethod.PUT, members, "{\"username\": \"Disaridan\", \"role\": \"VIEWER\"}")).hasStatusOk();
        assertThat(call(outsider, HttpMethod.GET, "/api/projects/" + payHub, null)).hasStatusOk();
        assertThat(call(manager, HttpMethod.PUT, members, "{\"username\": \"disaridan\", \"role\": \"EDITOR\"}")).hasStatusOk();
        assertThat(call(manager, HttpMethod.PUT, members, "{\"username\": \"yok\", \"role\": \"EDITOR\"}")).hasStatus(404);

        String audit = body(call(manager, HttpMethod.GET, "/api/audit-events?projectId=" + payHub, null));
        assertThat(JsonPath.<String>read(audit, "$.items[0].actor")).isEqualTo("yonetici");
        assertThat(JsonPath.<String>read(audit, "$.items[0].targetType")).isEqualTo("MEMBER");
        assertThat(JsonPath.<String>read(audit, "$.items[0].details")).isEqualTo("Rol: İzleyici → Editör");

        // Çıkarılan üye, bir sonraki isteğinde API'yi göremez.
        assertThat(call(manager, HttpMethod.DELETE, members + "/" + outsider.getId(), null)).hasStatus(204);
        assertThat(call(outsider, HttpMethod.GET, "/api/projects/" + payHub, null)).hasStatus(404);
    }

    @Test
    void backgroundRunsKeepTheUserInTheAuditLog() throws Exception {
        long scenario = create("/api/scenarios", scenarioJson("Arka plan", payHubTest));
        assertThat(call(editor, HttpMethod.POST, "/api/scenarios/" + scenario + "/run?async=true",
                "{\"environments\": {\"" + payHub + "\": " + payHubEnv + "}}")).hasStatus(202);
        long deadline = System.currentTimeMillis() + 10_000;
        while (body(call(editor, HttpMethod.GET, "/api/runs", null)).contains("\"RUNNING\"")) {
            assertThat(System.currentTimeMillis()).isLessThan(deadline);
            Thread.sleep(50);
        }
        String audit = body(call(admin, HttpMethod.GET, "/api/audit-events?size=5", null));
        List<String> actors = JsonPath.read(audit, "$.items[?(@.action == 'RUN' && @.targetName == 'Arka plan')].actor");
        assertThat(actors).isNotEmpty().containsOnly("editor");
    }

    // --- yardımcılar ---

    private void expect(HttpMethod method, String uri, String json, int... statuses) {
        List<AppUser> callers = List.of(outsider, viewer, editor, manager);
        for (int i = 0; i < statuses.length; i++) {
            assertThat(call(callers.get(i), method, uri, json).getResponse().getStatus())
                    .as("%s %s, %s", method, uri, callers.get(i).getUsername()).isEqualTo(statuses[i]);
        }
    }

    private MvcTestResult call(AppUser user, HttpMethod method, String uri, String json) {
        var request = mvc.method(method).uri(uri).with(TestUsers.as(user));
        return json == null ? request.exchange()
                : request.contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private AppUser member(String username, ProjectRole role) {
        AppUser user = TestUsers.find(users, username, false);
        members.save(new ProjectMember(payHub, user.getId(), role));
        return user;
    }

    private long createTest(long projectId) {
        return create("/api/projects/" + projectId + "/test-cases", testJson("Durum"));
    }

    private long create(String uri, String json) {
        MvcTestResult result = call(admin, HttpMethod.POST, uri, json);
        assertThat(result).hasStatus(201);
        return ((Number) JsonPath.read(body(result), "$.id")).longValue();
    }

    private List<String> names(AppUser user, String uri) {
        return JsonPath.read(body(call(user, HttpMethod.GET, uri, null)), "$[*].name");
    }

    private static String testJson(String name) {
        return """
                {"name": "%s", "method": "GET", "path": "/durum",
                 "assertions": [{"type": "STATUS", "operator": "EQUALS", "expected": "200"}]}
                """.formatted(name);
    }

    private static String scenarioJson(String name, long... tests) {
        StringBuilder steps = new StringBuilder();
        for (int i = 0; i < tests.length; i++) {
            steps.append(i == 0 ? "" : ",").append("{\"testCaseId\": ").append(tests[i]).append(", \"key\": \"a").append(i).append("\"}");
        }
        return "{\"name\": \"" + name + "\", \"steps\": [" + steps + "]}";
    }

    private static String suiteJson(String name, long... tests) {
        return "{\"name\": \"" + name + "\", \"testCaseIds\": " + java.util.Arrays.toString(tests) + "}";
    }

    private String scheduleJson(String name, long scenarioId) {
        return "{\"name\": \"" + name + "\", \"scenarioId\": " + scenarioId + ", \"cron\": \"0 0 2 * * *\", "
                + "\"enabled\": false, " + bothEnvironments().substring(1);
    }

    private String bothEnvironments() {
        return "{\"environments\": {\"" + payHub + "\": " + payHubEnv + ", \"" + titan + "\": " + titanEnv + "}}";
    }

    private static String body(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
