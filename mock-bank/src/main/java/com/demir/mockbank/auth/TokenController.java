package com.demir.mockbank.auth;

import com.demir.mockbank.MockBankProperties;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * OAuth2 token adresi: "client credentials" akışı (RFC 6749, bölüm 4.4).
 *
 * <pre>
 * POST /oauth/token
 * Authorization: Basic base64(clientId:clientSecret)
 * Content-Type: application/x-www-form-urlencoded
 *
 * grant_type=client_credentials&scope=accounts
 * </pre>
 *
 * Client kimliği iki yoldan gelebilir; ikisini de destekliyoruz:
 * - Basic başlığı ("client_secret_basic"; TestHub bunu kullanır)
 * - Form alanları client_id ve client_secret ("client_secret_post")
 *
 * Hata yanıtları OAuth2 standardındaki biçimdedir ({"error": "invalid_client"}), bankanın kendi
 * {@code ApiError} biçiminde değil: token istemcileri (TestHub dahil) bu alanı okur.
 */
@RestController
class TokenController {

    /** Bu sunucunun tanıdığı yetki alanları (scope). İstemci istemezse hepsi verilir. */
    static final Set<String> SCOPES = Set.of("accounts", "transfers");

    private final TokenStore tokenStore;
    private final MockBankProperties properties;

    TokenController(TokenStore tokenStore, MockBankProperties properties) {
        this.tokenStore = tokenStore;
        this.properties = properties;
    }

    @PostMapping(path = "/oauth/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    ResponseEntity<Map<String, Object>> token(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam MultiValueMap<String, String> form) {

        String[] client = clientCredentials(authorization, form);
        if (client == null || !matches(client[0], properties.clientId())
                || !matches(client[1], properties.clientSecret())) {
            // 401 + WWW-Authenticate: istemciye "Basic ile kimliğini göster" der (RFC 6749, 5.2).
            return error(HttpStatus.UNAUTHORIZED, "invalid_client",
                    Map.of(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"mock-bank\""));
        }
        if (!"client_credentials".equals(form.getFirst("grant_type"))) {
            return error(HttpStatus.BAD_REQUEST, "unsupported_grant_type", Map.of());
        }

        String scope = form.getFirst("scope");
        List<String> requested = scope == null || scope.isBlank()
                ? SCOPES.stream().sorted().toList()
                : Arrays.stream(scope.trim().split("\\s+")).distinct().toList();
        if (!SCOPES.containsAll(requested)) {
            return error(HttpStatus.BAD_REQUEST, "invalid_scope", Map.of());
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("access_token", tokenStore.issue());
        body.put("token_type", "Bearer");
        body.put("expires_in", tokenStore.lifetimeSeconds());
        body.put("scope", String.join(" ", requested));
        // Token içeren yanıt hiçbir ara katmanda (proxy, tarayıcı) önbelleğe alınmamalı (RFC 6749, 5.1).
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    /** [clientId, clientSecret] ya da kimlik hiç gönderilmediyse null. */
    private static String[] clientCredentials(String authorization, MultiValueMap<String, String> form) {
        if (authorization != null && authorization.regionMatches(true, 0, "Basic ", 0, 6)) {
            try {
                String decoded = new String(Base64.getDecoder().decode(authorization.substring(6).trim()),
                        StandardCharsets.UTF_8);
                int colon = decoded.indexOf(':');
                if (colon < 0) {
                    return null;
                }
                // RFC 6749 2.3.1: id ve secret, Basic'e konmadan önce form kodlamasından geçirilir; geri açıyoruz.
                return new String[]{formDecode(decoded.substring(0, colon)), formDecode(decoded.substring(colon + 1))};
            } catch (IllegalArgumentException e) {
                return null; // Base64 değil
            }
        }
        String id = form.getFirst("client_id");
        String secret = form.getFirst("client_secret");
        return id == null || secret == null ? null : new String[]{id, secret};
    }

    /**
     * Sabit süreli karşılaştırma. String.equals ilk farklı karakterde durur; saldırgan yanıt süresini ölçerek
     * secret'ı karakter karakter tahmin edebilir. MessageDigest.isEqual her zaman tüm baytlara bakar.
     */
    private static boolean matches(String given, String expected) {
        return MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
    }

    private static String formDecode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code, Map<String, String> headers) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        headers.forEach(builder::header);
        return builder.body(Map.of("error", code));
    }
}
