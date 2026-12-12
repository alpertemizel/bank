package com.demir.testhub.testcase;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.apispec.ApiEndpoint;
import com.demir.testhub.apispec.ApiEndpointRepository;
import com.demir.testhub.apispec.ApiSpec;
import com.demir.testhub.apispec.ApiSpecRepository;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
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

import static org.assertj.core.api.Assertions.assertThat;

/** /api/projects/{projectId}/test-cases uç noktalarının uçtan uca testi (gerçek PostgreSQL ile). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TestCaseControllerTests {

    private static final String GET_PAYMENT = """
            {
              "name": "Ödeme sorgula",
              "description": "  ",
              "method": "get",
              "path": " /payments/{paymentId} ",
              "pathParams": {"paymentId": "PAY-001", "unused": "x"},
              "queryParams": [{"name": "expand", "value": "items"}, {"name": "expand", "value": "fees"}],
              "headers": [{"name": "Accept", "value": "application/json"}]
            }
            """;

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final ApiSpecRepository apiSpecRepository;
    private final ApiEndpointRepository apiEndpointRepository;
    private final TestCaseRepository testCaseRepository;

    private Project payHub;

    @Autowired
    TestCaseControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                            ApiSpecRepository apiSpecRepository, ApiEndpointRepository apiEndpointRepository,
                            TestCaseRepository testCaseRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.apiSpecRepository = apiSpecRepository;
        this.apiEndpointRepository = apiEndpointRepository;
        this.testCaseRepository = testCaseRepository;
    }

    @BeforeEach
    void setUp() {
        // Proje silinince ortam, spec, endpoint ve testler veritabanındaki ON DELETE CASCADE ile silinir.
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
    }

    @Test
    void createNormalizesAndStoresJsonFields() {
        MvcTestResult result = post(payHub.getId(), GET_PAYMENT);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).headers().containsHeader("Location");
        assertThat(result).bodyJson().extractingPath("$.method").isEqualTo("GET");
        assertThat(result).bodyJson().extractingPath("$.path").isEqualTo("/payments/{paymentId}");
        assertThat(result).bodyJson().extractingPath("$.description").isNull();
        // Path'te geçmeyen "unused" atıldı.
        assertThat(result).bodyJson().extractingPath("$.pathParams").isEqualTo(java.util.Map.of("paymentId", "PAY-001"));
        // Aynı adlı iki query parametresi ve sırası korunur.
        assertThat(result).bodyJson().extractingPath("$.queryParams[1].value").isEqualTo("fees");
        assertThat(result).bodyJson().extractingPath("$.headers[0].name").isEqualTo("Accept");
    }

    @Test
    void jsonFieldsSurviveRoundTripThroughDatabase() {
        long id = createdId(post(payHub.getId(), GET_PAYMENT));

        // Repository'den yeniden okumak, değerlerin gerçekten JSONB sütunlarından geri geldiğini gösterir.
        TestCase stored = testCaseRepository.findById(id).orElseThrow();
        assertThat(stored.getPathParams()).containsEntry("paymentId", "PAY-001");
        assertThat(stored.getQueryParams()).hasSize(2);
        assertThat(stored.getHeaders().getFirst().value()).isEqualTo("application/json");
    }

    @Test
    void listReturnsProjectTestsSortedByName() {
        post(payHub.getId(), GET_PAYMENT.replace("Ödeme sorgula", "B testi"));
        post(payHub.getId(), GET_PAYMENT.replace("Ödeme sorgula", "A testi"));
        Project titan = projectRepository.save(new Project("Titan", null));
        post(titan.getId(), GET_PAYMENT);

        MvcTestResult result = mvc.get().uri("/api/projects/{p}/test-cases", payHub.getId()).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$[*].name").asArray().containsExactly("A testi", "B testi");
    }

    @Test
    void duplicateNameReturns409() {
        post(payHub.getId(), GET_PAYMENT);

        assertThat(post(payHub.getId(), GET_PAYMENT)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void missingPathParamReturns400() {
        MvcTestResult result = post(payHub.getId(), """
                {"name": "T", "method": "GET", "path": "/payments/{paymentId}"}
                """);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("paymentId");
    }

    @Test
    void invalidRequestsReturn400() {
        assertThat(post(payHub.getId(), """
                {"name": "T", "method": "TRACE", "path": "/x"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post(payHub.getId(), """
                {"name": "T", "method": "GET", "path": "x"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post(payHub.getId(), """
                {"name": "T", "method": "GET", "path": "/x", "body": "{}"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post(payHub.getId(), """
                {"name": "", "method": "GET", "path": "/x"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(testCaseRepository.count()).isZero();
    }

    // Sırlar test case'te düz metin saklanmamalı; ortamın şifreli kimlik bilgisi kullanılmalı.
    @Test
    void authorizationHeaderIsRejected() {
        MvcTestResult result = post(payHub.getId(), """
                {"name": "T", "method": "GET", "path": "/x",
                 "headers": [{"name": "authorization", "value": "Bearer abc"}]}
                """);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("Kimlik bilgisi");
        assertThat(testCaseRepository.count()).isZero();
    }

    @Test
    void linksToEndpointOfSameProjectOnly() {
        ApiEndpoint endpoint = endpointOf(payHub);
        Project titan = projectRepository.save(new Project("Titan", null));
        ApiEndpoint titanEndpoint = endpointOf(titan);

        MvcTestResult linked = post(payHub.getId(), GET_PAYMENT.replace("{\n", "{\"apiEndpointId\": " + endpoint.getId() + ",\n"));
        assertThat(linked).hasStatus(HttpStatus.CREATED);
        assertThat(linked).bodyJson().extractingPath("$.apiEndpointId").asNumber().isEqualTo(endpoint.getId().intValue());

        MvcTestResult foreign = post(payHub.getId(), GET_PAYMENT
                .replace("Ödeme sorgula", "Başka")
                .replace("{\n", "{\"apiEndpointId\": " + titanEndpoint.getId() + ",\n"));
        assertThat(foreign).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void deletingSpecKeepsTestButUnlinksEndpoint() {
        ApiEndpoint endpoint = endpointOf(payHub);
        long id = createdId(post(payHub.getId(), GET_PAYMENT.replace("{\n", "{\"apiEndpointId\": " + endpoint.getId() + ",\n")));

        apiSpecRepository.deleteAll();

        MvcTestResult result = mvc.get().uri("/api/projects/{p}/test-cases/{id}", payHub.getId(), id).exchange();
        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.apiEndpointId").isNull();
    }

    @Test
    void updateChangesFieldsAnd409OnNameClash() {
        long id = createdId(post(payHub.getId(), GET_PAYMENT));
        post(payHub.getId(), GET_PAYMENT.replace("Ödeme sorgula", "Diğer"));

        MvcTestResult updated = put(payHub.getId(), id, """
                {"name": "Ödeme oluştur", "method": "POST", "path": "/payments", "body": "{\\"amount\\": 10}"}
                """);
        assertThat(updated).hasStatusOk();
        assertThat(updated).bodyJson().extractingPath("$.method").isEqualTo("POST");
        assertThat(updated).bodyJson().extractingPath("$.body").isEqualTo("{\"amount\": 10}");
        assertThat(updated).bodyJson().extractingPath("$.queryParams").asArray().isEmpty();

        assertThat(put(payHub.getId(), id, """
                {"name": "Diğer", "method": "GET", "path": "/x"}
                """)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void testOfAnotherProjectIsNotFound() {
        long id = createdId(post(payHub.getId(), GET_PAYMENT));
        Project titan = projectRepository.save(new Project("Titan", null));

        assertThat(mvc.get().uri("/api/projects/{p}/test-cases/{id}", titan.getId(), id).exchange())
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.delete().uri("/api/projects/{p}/test-cases/{id}", titan.getId(), id).exchange())
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void deleteReturns204() {
        long id = createdId(post(payHub.getId(), GET_PAYMENT));

        assertThat(mvc.delete().uri("/api/projects/{p}/test-cases/{id}", payHub.getId(), id).exchange())
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(testCaseRepository.count()).isZero();
    }

    @Test
    void unknownProjectReturns404() {
        assertThat(mvc.get().uri("/api/projects/{p}/test-cases", 999_999).exchange()).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(post(999_999L, GET_PAYMENT)).hasStatus(HttpStatus.NOT_FOUND);
    }

    private ApiEndpoint endpointOf(Project project) {
        ApiSpec spec = apiSpecRepository.save(new ApiSpec(project, "Payments API", "1.0", "api.yaml", "openapi: 3.0.0"));
        return apiEndpointRepository.save(
                new ApiEndpoint(spec, "GET", "/payments/{paymentId}", "getPayment", null, null, false));
    }

    private MvcTestResult post(Long projectId, String json) {
        return mvc.post().uri("/api/projects/{p}/test-cases", projectId)
                .contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private MvcTestResult put(Long projectId, long id, String json) {
        return mvc.put().uri("/api/projects/{p}/test-cases/{id}", projectId, id)
                .contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private long createdId(MvcTestResult result) {
        assertThat(result).hasStatus(HttpStatus.CREATED);
        String location = result.getResponse().getHeader("Location");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }
}
