package com.demir.testhub.environment;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.crypto.SecretCipher;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * /api/projects/{p}/environments/{id}/credential uç noktalarının uçtan uca testi.
 *
 * JdbcTemplate ile tabloya doğrudan bakıyoruz: "veritabanında gerçekten şifreli mi duruyor?"
 * sorusunu entity üzerinden değil, ham SQL ile doğrulamak daha güvenilir.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EnvironmentCredentialControllerTests {

    private static final String TOKEN = "test-token-1234567890-abcd";

    private final MockMvcTester mvc;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final JdbcTemplate jdbc;
    private final SecretCipher secretCipher;

    private Project payHub;
    private Environment dev;

    @Autowired
    EnvironmentCredentialControllerTests(MockMvcTester mvc, ProjectRepository projectRepository,
                                         EnvironmentRepository environmentRepository, JdbcTemplate jdbc,
                                         SecretCipher secretCipher) {
        this.mvc = mvc;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.jdbc = jdbc;
        this.secretCipher = secretCipher;
    }

    @BeforeEach
    void setUp() {
        environmentRepository.deleteAll();
        projectRepository.deleteAll();
        payHub = projectRepository.save(new Project("PayHub", null));
        dev = environmentRepository.save(new Environment(payHub, "DEV", "https://payhub-dev.demir.local"));
    }

    @Test
    void saveBearerStoresEncryptedAndReturnsMasked() {
        MvcTestResult result = put(dev.getId(), """
                {"authType": "BEARER", "secret": "%s"}
                """.formatted(TOKEN));

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.credential.authType").isEqualTo("BEARER");
        assertThat(result).bodyJson().extractingPath("$.credential.maskedSecret").isEqualTo("****abcd");
        // Yanıtın hiçbir yerinde token geçmemeli.
        assertThat(result).bodyText().doesNotContain(TOKEN);

        String stored = storedSecret(dev.getId());
        assertThat(stored).startsWith("v1:").doesNotContain(TOKEN);
        assertThat(secretCipher.decrypt(stored)).isEqualTo(TOKEN);
    }

    @Test
    void basicPasswordIsFullyMasked() {
        MvcTestResult result = put(dev.getId(), """
                {"authType": "BASIC", "username": " tester ", "secret": "a-very-long-password-123"}
                """);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.credential.username").isEqualTo("tester");
        assertThat(result).bodyJson().extractingPath("$.credential.maskedSecret").isEqualTo("****");
    }

    @Test
    void basicWithoutUsernameReturns400() {
        assertThat(put(dev.getId(), """
                {"authType": "BASIC", "secret": "parola"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void apiKeyRequiresValidHeaderName() {
        assertThat(put(dev.getId(), """
                {"authType": "API_KEY", "headerName": "X-API-Key", "secret": "%s"}
                """.formatted(TOKEN)))
                .hasStatusOk()
                .bodyJson().extractingPath("$.credential.headerName").isEqualTo("X-API-Key");

        // Satır sonu ile sahte başlık ekleme denemesi ve istemcinin yönettiği bir başlık.
        assertThat(put(dev.getId(), """
                {"authType": "API_KEY", "headerName": "X-Key\\r\\nX-Admin: 1", "secret": "x"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(put(dev.getId(), """
                {"authType": "API_KEY", "headerName": "Host", "secret": "x"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void firstSaveWithoutSecretReturns400() {
        assertThat(put(dev.getId(), """
                {"authType": "BEARER"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(storedSecret(dev.getId())).isNull();
    }

    @Test
    void emptySecretWithSameTypeKeepsStoredSecret() {
        put(dev.getId(), """
                {"authType": "BASIC", "username": "old", "secret": "parola"}
                """);
        String before = storedSecret(dev.getId());

        assertThat(put(dev.getId(), """
                {"authType": "BASIC", "username": "new", "secret": ""}
                """)).hasStatusOk()
                .bodyJson().extractingPath("$.credential.username").isEqualTo("new");
        assertThat(storedSecret(dev.getId())).isEqualTo(before);
    }

    @Test
    void changingTypeWithoutSecretReturns400() {
        put(dev.getId(), """
                {"authType": "BEARER", "secret": "%s"}
                """.formatted(TOKEN));

        assertThat(put(dev.getId(), """
                {"authType": "BASIC", "username": "tester"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void deleteRemovesCredential() {
        put(dev.getId(), """
                {"authType": "BEARER", "secret": "%s"}
                """.formatted(TOKEN));

        assertThat(mvc.delete().uri("/api/projects/{p}/environments/{id}/credential", payHub.getId(), dev.getId()))
                .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/projects/{p}/environments/{id}", payHub.getId(), dev.getId()))
                .hasStatusOk()
                .bodyJson().extractingPath("$.credential").isNull();
        assertThat(storedSecret(dev.getId())).isNull();
    }

    @Test
    void updatingEnvironmentKeepsCredential() {
        put(dev.getId(), """
                {"authType": "BEARER", "secret": "%s"}
                """.formatted(TOKEN));

        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}", payHub.getId(), dev.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "DEV", "baseUrl": "https://payhub-dev2.demir.local"}
                        """))
                .hasStatusOk()
                .bodyJson().extractingPath("$.credential.authType").isEqualTo("BEARER");
    }

    @Test
    void credentialOfAnotherProjectsEnvironmentReturns404() {
        Project titan = projectRepository.save(new Project("Titan", null));

        assertThat(mvc.put().uri("/api/projects/{p}/environments/{id}/credential", titan.getId(), dev.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"authType": "BEARER", "secret": "x"}
                        """))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void unknownAuthTypeReturns400() {
        assertThat(put(dev.getId(), """
                {"authType": "OAUTH9", "secret": "x"}
                """)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void requestToStringDoesNotLeakSecret() {
        assertThat(new CredentialRequest(AuthType.BEARER, null, null, TOKEN, null, null).toString()).doesNotContain(TOKEN);
    }

    private MvcTestResult put(Long environmentId, String json) {
        return mvc.put().uri("/api/projects/{p}/environments/{id}/credential", payHub.getId(), environmentId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    private String storedSecret(Long environmentId) {
        return jdbc.queryForObject("SELECT auth_secret_encrypted FROM environment WHERE id = ?",
                String.class, environmentId);
    }
}
