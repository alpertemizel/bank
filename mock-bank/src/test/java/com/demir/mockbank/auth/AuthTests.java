package com.demir.mockbank.auth;

import com.demir.mockbank.MockBankTestSupport;
import com.demir.mockbank.MutableClock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** POST /oauth/token ve /api altındaki Bearer kontrolü. */
class AuthTests extends MockBankTestSupport {

    @Autowired
    AuthTests(MockMvcTester mvc, MutableClock clock) {
        super(mvc, clock);
    }

    @Test
    void basicCredentialsGetABearerTokenWithAllScopes() {
        MvcTestResult result = tokenRequest(basic("testhub", "testhub-secret"), "grant_type=client_credentials");

        assertThat(result).hasStatusOk();
        assertThat(result).headers().hasValue(HttpHeaders.CACHE_CONTROL, "no-store");
        assertThat(result).bodyJson().extractingPath("$.token_type").isEqualTo("Bearer");
        assertThat(result).bodyJson().extractingPath("$.expires_in").asNumber().isEqualTo(3600);
        assertThat(result).bodyJson().extractingPath("$.scope").isEqualTo("accounts transfers");
        assertThat(result).bodyJson().extractingPath("$.access_token").asString().hasSizeGreaterThan(20);
    }

    @Test
    void formCredentialsAndRequestedScopeAreAccepted() {
        MvcTestResult result = tokenRequest(null,
                "grant_type=client_credentials&client_id=testhub&client_secret=testhub-secret&scope=accounts");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.scope").isEqualTo("accounts");
    }

    @Test
    void wrongSecretIsInvalidClient() {
        MvcTestResult result = tokenRequest(basic("testhub", "yanlis"), "grant_type=client_credentials");

        assertThat(result).hasStatus(401);
        assertThat(result).headers().containsHeader(HttpHeaders.WWW_AUTHENTICATE);
        assertThat(result).bodyJson().extractingPath("$.error").isEqualTo("invalid_client");
    }

    @Test
    void missingCredentialsIsInvalidClient() {
        assertThat(tokenRequest(null, "grant_type=client_credentials")).hasStatus(401);
    }

    @Test
    void otherGrantTypesAndUnknownScopesAreRejected() {
        MvcTestResult grant = tokenRequest(basic("testhub", "testhub-secret"), "grant_type=password");
        assertThat(grant).hasStatus(400);
        assertThat(grant).bodyJson().extractingPath("$.error").isEqualTo("unsupported_grant_type");

        MvcTestResult scope = tokenRequest(basic("testhub", "testhub-secret"), "grant_type=client_credentials&scope=admin");
        assertThat(scope).hasStatus(400);
        assertThat(scope).bodyJson().extractingPath("$.error").isEqualTo("invalid_scope");
    }

    @Test
    void apiRequiresAValidBearerToken() {
        MvcTestResult missing = mvc.get().uri("/api/accounts").exchange();
        assertThat(missing).hasStatus(401);
        assertThat(missing).headers().hasValue(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"");
        assertThat(missing).bodyJson().extractingPath("$.errorCode").isEqualTo("UNAUTHORIZED");

        assertThat(get("/api/accounts", "uydurma-token")).hasStatus(401);
        assertThat(get("/api/accounts", token())).hasStatusOk();
    }

    @Test
    void tokenExpiresAfterItsLifetime() {
        String token = token();
        clock.advance(Duration.ofMinutes(59));
        assertThat(get("/api/accounts", token)).hasStatusOk();

        clock.advance(Duration.ofMinutes(1));
        assertThat(get("/api/accounts", token)).hasStatus(401);
    }

    @Test
    void resetKeepsIssuedTokensValid() {
        String token = token();
        assertThat(mvc.post().uri("/admin/reset").exchange()).hasStatusOk();

        assertThat(get("/api/accounts", token)).hasStatusOk();
    }

    private MvcTestResult tokenRequest(String authorization, String form) {
        var request = mvc.post().uri("/oauth/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content(form);
        if (authorization != null) {
            request = request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return request.exchange();
    }
}
