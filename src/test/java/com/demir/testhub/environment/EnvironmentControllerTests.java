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

    @Test
    void createForUnknownProjectReturns404() {
        assertThat(post(999_999L, """
                {"name": "DEV", "baseUrl": "https://x.local"}
                """)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void createDuplicateNameInSameProjectReturns409() {
        environmentRepository.save(new Environment(payHub, "UAT", "https://uat.local"));

        assertThat(post(payHub.getId(), """
                {"name": "uat", "baseUrl": "https://uat2.local"}
                """)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void sameNameInDifferentProjectsIsAllowed() {
        Project titan = projectRepository.save(new Project("Titan", null));
        environmentRepository.save(new Environment(payHub, "DEV", "https://payhub-dev.local"));

        assertThat(post(titan.getId(), """
                {"name": "DEV", "baseUrl": "https://titan-dev.local"}
                """)).hasStatus(HttpStatus.CREATED);
    }

    @Test
    void listReturnsOnlyThisProjectsEnvironmentsSortedByName() {
        Project titan = projectRepository.save(new Project("Titan", null));
        environmentRepository.save(new Environment(payHub, "UAT", "https://uat.local"));
        environmentRepository.save(new Environment(payHub, "DEV", "https://dev.local"));
        environmentRepository.save(new Environment(titan, "TEST", "https://titan-test.local"));

        assertThat(mvc.get().uri("/api/projects/{p}/environments", payHub.getId()))
                .hasStatusOk()
                .bodyJson().extractingPath("$[*].name").asArray().containsExactly("DEV", "UAT");
    }

    @Test
    void getEnvironmentOfAnotherProjectReturns404() {
        Project titan = projectRepository.save(new Project("Titan", null));
        Environment titanDev = environmentRepository.save(new Environment(titan, "DEV", "https://titan-dev.local"));

        assertThat(mvc.get().uri("/api/projects/{p}/environments/{id}", payHub.getId(), titanDev.getId()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void updateChangesNameAndUrl() {
        Environment env = environmentRepository.save(new Environment(payHub, "DEV", "https://old.local"));

        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}", payHub.getId(), env.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "TEST", "baseUrl": "https://new.local"}
                        """))
                .hasStatusOk()
                .bodyJson().extractingPath("$.baseUrl").isEqualTo("https://new.local");

        assertThat(environmentRepository.findById(env.getId()))
                .get()
                .extracting(Environment::getName)
                .isEqualTo("TEST");
    }

    @Test
    void updateToExistingNameReturns409() {
        environmentRepository.save(new Environment(payHub, "UAT", "https://uat.local"));
        Environment dev = environmentRepository.save(new Environment(payHub, "DEV", "https://dev.local"));

        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}", payHub.getId(), dev.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "UAT", "baseUrl": "https://dev.local"}
                        """))
                .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void deleteReturns204ThenGetReturns404() {
        Environment env = environmentRepository.save(new Environment(payHub, "DEV", "https://dev.local"));

        assertThat(mvc.delete().uri("/api/projects/{p}/environments/{id}", payHub.getId(), env.getId()))
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/projects/{p}/environments/{id}", payHub.getId(), env.getId()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void deletingProjectAlsoDeletesItsEnvironments() {
        environmentRepository.save(new Environment(payHub, "DEV", "https://dev.local"));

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
