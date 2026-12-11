package com.demir.testhub.apispec;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * /api/projects/{projectId}/api-specs uç noktalarının uçtan uca testi (gerçek PostgreSQL ile).
 * Örnek spec dosyaları src/test/resources/openapi/ altında.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiSpecControllerTests {

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final ApiSpecRepository apiSpecRepository;
    private final ApiEndpointRepository apiEndpointRepository;

    private Project payHub;

    @Autowired
    ApiSpecControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                           ApiSpecRepository apiSpecRepository, ApiEndpointRepository apiEndpointRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.apiSpecRepository = apiSpecRepository;
        this.apiEndpointRepository = apiEndpointRepository;
    }

    @BeforeEach
    void setUp() {
        // Proje silinince ortamları, spec'leri ve endpoint'leri de ON DELETE CASCADE ile gider.
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
    }

    @Test
    void importOpenApi3YamlReturns201WithEndpointCount() {
        MvcTestResult result = upload(payHub.getId(), "payhub-openapi.yaml", resource("payhub-openapi.yaml"));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).headers().containsHeader("Location");
        assertThat(result).bodyJson().extractingPath("$.title").isEqualTo("PayHub Payments API");
        assertThat(result).bodyJson().extractingPath("$.version").isEqualTo("1.2.0");
        assertThat(result).bodyJson().extractingPath("$.fileName").isEqualTo("payhub-openapi.yaml");
        assertThat(result).bodyJson().extractingPath("$.endpointCount").asNumber().isEqualTo(4);
    }

    @Test
    void endpointsAreListedInFileOrderWithDetails() {
        Long specId = importPayHub();

        MvcTestResult result = mvc.get()
                .uri("/api/projects/{p}/api-specs/{id}/endpoints", payHub.getId(), specId)
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$[*].httpMethod").asArray()
                .containsExactly("GET", "POST", "GET", "DELETE");
        assertThat(result).bodyJson().extractingPath("$[*].path").asArray()
                .containsExactly("/payments", "/payments", "/payments/{paymentId}", "/payments/{paymentId}");
        assertThat(result).bodyJson().extractingPath("$[1].operationId").isEqualTo("createPayment");
        assertThat(result).bodyJson().extractingPath("$[1].tag").isEqualTo("Payments");
        assertThat(result).bodyJson().extractingPath("$[3].deprecated").isEqualTo(true);
    }

    @Test
    void importSwagger2JsonIsAlsoSupported() {
        MvcTestResult result = upload(payHub.getId(), "titan-swagger2.json", resource("titan-swagger2.json"));

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).bodyJson().extractingPath("$.title").isEqualTo("Titan Accounts API");
        assertThat(result).bodyJson().extractingPath("$.endpointCount").asNumber().isEqualTo(1);
    }

    @Test
    void listReturnsSpecsWithEndpointCounts() {
        importPayHub();
        upload(payHub.getId(), "titan-swagger2.json", resource("titan-swagger2.json"));

        assertThat(mvc.get().uri("/api/projects/{p}/api-specs", payHub.getId()))
                .hasStatusOk()
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$[*].title").asArray()
                            .containsExactly("PayHub Payments API", "Titan Accounts API");
                    assertThat(json).extractingPath("$[*].endpointCount").asArray()
                            .containsExactly(4, 1);
                });
    }

    @Test
    void invalidFileReturns400() {
        assertThat(upload(payHub.getId(), "notes.txt", "bu bir OpenAPI dosyası değil"))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void specWithoutPathsReturns400() {
        assertThat(upload(payHub.getId(), "empty.yaml", """
                openapi: 3.0.3
                info:
                  title: Boş API
                  version: '1'
                paths: {}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void emptyFileReturns400() {
        assertThat(upload(payHub.getId(), "empty.yaml", "")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void sameTitleInSameProjectReturns409() {
        importPayHub();

        assertThat(upload(payHub.getId(), "again.yaml", resource("payhub-openapi.yaml")))
                .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void importForUnknownProjectReturns404() {
        assertThat(upload(999_999L, "payhub-openapi.yaml", resource("payhub-openapi.yaml")))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void specOfAnotherProjectReturns404() {
        Project titan = projectRepository.save(new Project("Titan", null));
        Long payHubSpecId = importPayHub();

        assertThat(mvc.get().uri("/api/projects/{p}/api-specs/{id}", titan.getId(), payHubSpecId))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void deleteRemovesSpecAndItsEndpoints() {
        Long specId = importPayHub();

        assertThat(mvc.delete().uri("/api/projects/{p}/api-specs/{id}", payHub.getId(), specId))
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(apiSpecRepository.count()).isZero();
        assertThat(apiEndpointRepository.count()).isZero();
    }

    private Long importPayHub() {
        upload(payHub.getId(), "payhub-openapi.yaml", resource("payhub-openapi.yaml"));
        return apiSpecRepository.findAll().stream()
                .filter(s -> s.getTitle().equals("PayHub Payments API"))
                .findFirst().orElseThrow().getId();
    }

    /** MockMultipartFile: testte "tarayıcıdan yüklenmiş dosya" yerine geçen sahte dosya. */
    private MvcTestResult upload(Long projectId, String fileName, String content) {
        MockMultipartFile file = new MockMultipartFile(
                "file", fileName, "application/octet-stream", content.getBytes(StandardCharsets.UTF_8));
        return mvc.post().uri("/api/projects/{p}/api-specs", projectId)
                .multipart()
                .file(file)
                .exchange();
    }

    private static String resource(String name) {
        try {
            return new ClassPathResource("openapi/" + name).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
