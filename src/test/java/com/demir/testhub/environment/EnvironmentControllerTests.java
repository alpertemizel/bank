package com.demir.testhub.environment;

import com.demir.testhub.TestcontainersConfiguration;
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

/**
 * /api/projects/{projectId}/environments uç noktalarının uçtan uca testi (gerçek PostgreSQL ile).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EnvironmentControllerTests {

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;

    private Project payHub;

    @Autowired
    EnvironmentControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                               EnvironmentRepository environmentRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
    }

    @BeforeEach
    void setUp() {
        environmentRepository.deleteAll();
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
    }

    @Test
    void createReturns201AndNormalizesNameAndUrl() {
        MvcTestResult result = post(payHub.getId(), """
                {"name": " dev ", "baseUrl": "https://payhub-dev.demir.local/"}
                """);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).headers().containsHeader("Location");
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("DEV");
        assertThat(result).bodyJson().extractingPath("$.baseUrl").isEqualTo("https://payhub-dev.demir.local");
        assertThat(result).bodyJson().extractingPath("$.projectId").asNumber().isEqualTo(payHub.getId().intValue());
    }

    @Test
    void createWithInvalidUrlReturns400() {
        assertThat(post(payHub.getId(), """
                {"name": "DEV", "baseUrl": "ftp://payhub"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // SSRF: application.yml'daki allowlist yalnızca *.demir.local'e izin veriyor.
    @Test
    void createWithHostOutsideAllowlistReturns400AndSavesNothing() {
        MvcTestResult result = post(payHub.getId(), """
                {"name": "PROD", "baseUrl": "https://payhub.demirbank.com.tr"}
                """);

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("allowlist");
        assertThat(environmentRepository.count()).isZero();
    }

    @Test
    void createWithCloudMetadataAddressReturns400() {
        assertThat(post(payHub.getId(), """
                {"name": "DEV", "baseUrl": "http://169.254.169.254/latest/meta-data"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void updateToHostOutsideAllowlistReturns400AndKeepsOldUrl() {
        Environment env = environmentRepository.save(new Environment(payHub, "DEV", "https://dev.demir.local"));

        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}", payHub.getId(), env.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "DEV", "baseUrl": "http://localhost:8080"}
                        """))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(environmentRepository.findById(env.getId()))
                .get()
                .extracting(Environment::getBaseUrl)
                .isEqualTo("https://dev.demir.local");
    }

    @Test
    void createForUnknownProjectReturns404() {
        assertThat(post(999_999L, """
                {"name": "DEV", "baseUrl": "https://x-dev.demir.local"}
                """)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void createDuplicateNameInSameProjectReturns409() {
        environmentRepository.save(new Environment(payHub, "UAT", "https://uat.demir.local"));

        assertThat(post(payHub.getId(), """
                {"name": "uat", "baseUrl": "https://uat2.demir.local"}
                """)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void sameNameInDifferentProjectsIsAllowed() {
        Project titan = projectRepository.save(new Project("Titan", null));
        environmentRepository.save(new Environment(payHub, "DEV", "https://payhub-dev.demir.local"));

        assertThat(post(titan.getId(), """
                {"name": "DEV", "baseUrl": "https://titan-dev.demir.local"}
                """)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void listReturnsOnlyThisProjectsEnvironmentsSortedByName() {
        Project titan = projectRepository.save(new Project("Titan", null));
        environmentRepository.save(new Environment(payHub, "UAT", "https://uat.demir.local"));
        environmentRepository.save(new Environment(payHub, "DEV", "https://dev.demir.local"));
        environmentRepository.save(new Environment(titan, "TEST", "https://titan-test.demir.local"));

        assertThat(mvc.get().uri("/api/projects/{p}/environments", payHub.getId()))
                .hasStatusOk()
                .bodyJson().extractingPath("$[*].name").asArray().containsExactly("DEV", "UAT");
    }

    @Test
    void getEnvironmentOfAnotherProjectReturns404() {
        Project titan = projectRepository.save(new Project("Titan", null));
        Environment titanDev = environmentRepository.save(new Environment(titan, "DEV", "https://titan-dev.demir.local"));

        assertThat(mvc.get().uri("/api/projects/{p}/environments/{id}", payHub.getId(), titanDev.getId()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void updateChangesNameAndUrl() {
        Environment env = environmentRepository.save(new Environment(payHub, "DEV", "https://old.demir.local"));

        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}", payHub.getId(), env.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "TEST", "baseUrl": "https://new.demir.local"}
                        """))
                .hasStatusOk()
                .bodyJson().extractingPath("$.baseUrl").isEqualTo("https://new.demir.local");

        assertThat(environmentRepository.findById(env.getId()))
                .get()
                .extracting(Environment::getName)
                .isEqualTo("TEST");
    }

    @Test
    void updateToExistingNameReturns409() {
        environmentRepository.save(new Environment(payHub, "UAT", "https://uat.demir.local"));
        Environment dev = environmentRepository.save(new Environment(payHub, "DEV", "https://dev.demir.local"));

        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}", payHub.getId(), dev.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "UAT", "baseUrl": "https://dev.demir.local"}
                        """))
                .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void deleteReturns204ThenGetReturns404() {
        Environment env = environmentRepository.save(new Environment(payHub, "DEV", "https://dev.demir.local"));

        assertThat(mvc.delete().uri("/api/projects/{p}/environments/{id}", payHub.getId(), env.getId()))
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/projects/{p}/environments/{id}", payHub.getId(), env.getId()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void deletingProjectAlsoDeletesItsEnvironments() {
        environmentRepository.save(new Environment(payHub, "DEV", "https://dev.demir.local"));

        assertThat(mvc.delete().uri("/api/projects/{id}", payHub.getId()))
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(environmentRepository.count()).isZero();
    }

    private MvcTestResult post(Long projectId, String json) {
        return mvc.post().uri("/api/projects/{p}/environments", projectId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }
}
