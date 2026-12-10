package com.demir.testhub.project;

import com.demir.testhub.TestcontainersConfiguration;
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
 * /api/projects uç noktalarının uçtan uca testi: HTTP isteği → Controller → Service → gerçek PostgreSQL.
 *
 * MockMvcTester: gerçek bir sunucu açmadan Spring MVC'ye HTTP isteği gönderir ve
 * yanıtı AssertJ ile (assertThat(...)) kontrol etmemizi sağlar.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProjectControllerTests {

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;

    // Testlerde de constructor injection kullanılır. Uygulama kodunun aksine, JUnit test
    // sınıflarında Spring'in constructor'ı doldurması için @Autowired yazmak gerekir.
    @Autowired
    ProjectControllerTests(MockMvcTester mvc, ProjectRepository projectRepository) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
    }

    // Her test temiz bir tabloyla başlasın; testler birbirini etkilemesin.
    @BeforeEach
    void cleanDatabase() {
        projectRepository.deleteAll();
    }

    @Test
    void createReturns201WithLocationAndBody() {
        MvcTestResult result = post("""
                {"name": "PayHub", "description": "Ödeme servisi"}
                """);

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result).headers().containsHeader("Location");
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("PayHub");
        assertThat(result).bodyJson().extractingPath("$.id").isNotNull();
        assertThat(result).bodyJson().extractingPath("$.createdAt").isNotNull();
    }

    @Test
    void createWithBlankNameReturns400() {
        assertThat(post("""
                {"name": "   "}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void createWithDuplicateNameReturns409() {
        projectRepository.save(new Project("Titan", null));

        assertThat(post("""
                {"name": "Titan"}
                """)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void listReturnsProjectsSortedByName() {
        projectRepository.save(new Project("Titan", null));
        projectRepository.save(new Project("Fabric", null));

        assertThat(mvc.get().uri("/api/projects"))
                .hasStatusOk()
                .bodyJson().extractingPath("$[*].name").asArray().containsExactly("Fabric", "Titan");
    }

    @Test
    void getUnknownIdReturns404() {
        assertThat(mvc.get().uri("/api/projects/{id}", 999_999))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.detail").isEqualTo("Proje bulunamadı: 999999");
    }

    @Test
    void updateChangesNameAndDescription() {
        Project project = projectRepository.save(new Project("PayHub", "eski"));

        assertThat(mvc.put().uri("/api/projects/{id}", project.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "PayHub v2", "description": "yeni"}
                        """))
                .hasStatusOk()
                .bodyJson().extractingPath("$.name").isEqualTo("PayHub v2");

        assertThat(projectRepository.findById(project.getId()))
                .get()
                .extracting(Project::getDescription)
                .isEqualTo("yeni");
    }

    @Test
    void updateKeepingSameNameIsAllowed() {
        Project project = projectRepository.save(new Project("PayHub", null));

        assertThat(mvc.put().uri("/api/projects/{id}", project.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "PayHub", "description": "sadece açıklama değişti"}
                        """))
                .hasStatusOk();
    }

    @Test
    void updateToAnotherProjectsNameReturns409() {
        projectRepository.save(new Project("Titan", null));
        Project project = projectRepository.save(new Project("PayHub", null));

        assertThat(mvc.put().uri("/api/projects/{id}", project.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Titan"}
                        """))
                .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void deleteReturns204ThenGetReturns404() {
        Project project = projectRepository.save(new Project("Fabric", null));

        assertThat(mvc.delete().uri("/api/projects/{id}", project.getId()))
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/projects/{id}", project.getId()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    private MvcTestResult post(String json) {
        return mvc.post().uri("/api/projects")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }
}
