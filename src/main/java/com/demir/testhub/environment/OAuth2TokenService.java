package com.demir.testhub.environment;

import com.demir.testhub.common.UpstreamException;
import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.OutboundHttpClient;
import com.demir.testhub.outbound.OutboundRequest;
import com.demir.testhub.outbound.OutboundResponse;
import com.demir.testhub.outbound.UrlGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * OAuth2 "client credentials" akışıyla access token alır ve süresi dolana kadar bellekte saklar.
 *
 * Client credentials nedir? Bir kullanıcı adına değil, bir UYGULAMA adına (burada TestHub) token almanın yolu.
 * Uygulama, yetkilendirme sunucusunun token adresine kendi kimliğini (client id + client secret) gönderir:
 *
 *   POST /oauth2/token
 *   Authorization: Basic base64(clientId:clientSecret)
 *   Content-Type: application/x-www-form-urlencoded
 *
 *   grant_type=client_credentials&scope=payments.read
 *
 * Sunucu {"access_token": "...", "token_type": "Bearer", "expires_in": 3600} döner. Sonraki isteklere
 * "Authorization: Bearer <access_token>" eklenir. (Kural metni: RFC 6749, bölüm 4.4)
 *
 * Önbellek (cache): Her test için yeni token almak hem yavaş hem de token sunucusunu gereksiz yorar. Token,
 * süresinin bitmesine {@link #EXPIRY_MARGIN} kala kadar tekrar kullanılır. Bellekte durur, veritabanına
 * hiç yazılmaz; uygulama yeniden başlayınca kaybolur, ilk istekte yenisi alınır.
 *
 * Güvenlik:
 * - Token adresine giden istek de OutboundHttpClient'tan geçer: allowlist (SSRF), yönlendirme izlenmez,
 *   süre ve boyut sınırları aynı.
 * - Hata mesajlarına token sunucusunun gövdesi konmaz; yalnızca HTTP durum kodu ve standart "error" kodu.
 */
@Service
public class OAuth2TokenService {

    private static final Logger log = LoggerFactory.getLogger(OAuth2TokenService.class);

    /** Token'ı süresi bitmeden bu kadar önce yenile: istek yoldayken süresi dolmasın. */
    static final Duration EXPIRY_MARGIN = Duration.ofSeconds(30);
    /** Sunucu expires_in göndermezse token'ı en fazla bu kadar kullan. */
    static final Duration DEFAULT_LIFETIME = Duration.ofMinutes(1);
    // RFC 6749'daki "error" kodları yalnızca bu karakterlerden oluşur. Başka bir şey gelirse mesaja koymayız.
    private static final Pattern ERROR_CODE = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");

    /**
     * Önbellekteki token.
     *
     * @param fingerprint kimlik bilgisinin o anki hali (adres, client id, scope, şifreli secret). Kimlik bilgisi
     *                    değişirse parmak izi de değişir ve eski token kullanılmaz. Şifreli secret her kayıtta
     *                    farklıdır (rastgele IV), bu yüzden aynı secret yeniden kaydedilse bile token yenilenir.
     */
    private record CachedToken(String fingerprint, AccessToken token) {
    }

    // ConcurrentHashMap: aynı anda birden çok thread (paralel test çalıştırmaları) güvenle okuyup yazabilir.
    // Anahtar: ortam id'si. Her ortamın tek kimlik bilgisi olduğundan ortam başına en fazla bir token var.
    private final Map<Long, CachedToken> cache = new ConcurrentHashMap<>();

    private final UrlGuard urlGuard;
    private final OutboundHttpClient httpClient;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    // İki constructor olduğu için Spring'e hangisini kullanacağını @Autowired ile söylüyoruz.
    @Autowired
    public OAuth2TokenService(UrlGuard urlGuard, OutboundHttpClient httpClient, JsonMapper jsonMapper) {
        this(urlGuard, httpClient, jsonMapper, Clock.systemUTC());
    }

    // Testlerde zamanı ileri sarabilmek için Clock dışarıdan verilebilir.
    OAuth2TokenService(UrlGuard urlGuard, OutboundHttpClient httpClient, JsonMapper jsonMapper, Clock clock) {
        this.urlGuard = urlGuard;
        this.httpClient = httpClient;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /** Önbellekte geçerli bir token varsa onu, yoksa yenisini döner. */
    public AccessToken getToken(Environment environment, String clientSecret) {
        CachedToken cached = cache.get(environment.getId());
        if (cached != null && cached.fingerprint().equals(fingerprint(environment))
                && clock.instant().isBefore(cached.token().refreshAt())) {
            return cached.token();
        }
        return fetch(environment, clientSecret);
    }

    /**
     * Önbelleğe bakmadan token sunucusundan yeni token alır ve önbelleğe koyar.
     *
     * Paralel iki test aynı anda token'sız kalırsa ikisi de yeni token alabilir; bu zararsızdır (ikisi de
     * geçerli) ve kilitlemekten (biri ağ isteği yaparken diğerini bekletmekten) basittir.
     *
     * @throws UpstreamException token alınamadıysa (502/504)
     */
    public AccessToken fetch(Environment environment, String clientSecret) {
        URI uri = urlGuard.validate(environment.getAuthTokenUrl());

        // RFC 6749 2.3.1: client id ve secret Basic başlığına konmadan önce form kodlamasından geçirilir.
        String basic = Base64.getEncoder().encodeToString(
                (formEncode(environment.getAuthUsername()) + ":" + formEncode(clientSecret))
                        .getBytes(StandardCharsets.UTF_8));
        String body = "grant_type=client_credentials"
                + (environment.getAuthScope() == null ? "" : "&scope=" + formEncode(environment.getAuthScope()));
        List<HttpHeader> headers = List.of(
                new HttpHeader(HttpHeaders.AUTHORIZATION, "Basic " + basic),
                new HttpHeader(HttpHeaders.CONTENT_TYPE, "application/x-www-form-urlencoded"),
                new HttpHeader(HttpHeaders.ACCEPT, "application/json"));

        OutboundResponse response = httpClient.send(new OutboundRequest("POST", uri, headers, body));
        log.info("OAuth2 token isteği: ortam={} {} -> {} ({} ms)", environment.getName(),
                uri.getScheme() + "://" + uri.getAuthority() + uri.getRawPath(), response.status(), response.durationMs());

        AccessToken token = parse(response);
        cache.put(environment.getId(), new CachedToken(fingerprint(environment), token));
        return token;
    }

    /** Ortamın kimlik bilgisi değişti ya da silindi: eski token'ı unut. */
    public void evict(Long environmentId) {
        cache.remove(environmentId);
    }

    private AccessToken parse(OutboundResponse response) {
        JsonNode json = readJson(response.body());
        if (response.status() != 200) {
            // Ör. {"error": "invalid_client"}. error_description'ı göstermiyoruz: serbest metindir,
            // içinde ne olacağını bilemeyiz.
            String error = json == null ? null : text(json, "error");
            String code = error != null && ERROR_CODE.matcher(error).matches() ? " (" + error + ")" : "";
            throw new UpstreamException(HttpStatus.BAD_GATEWAY,
                    "Token alınamadı: token adresi HTTP " + response.status() + " döndü" + code);
        }
        String accessToken = json == null ? null : text(json, "access_token");
        if (accessToken == null || accessToken.isBlank()) {
            throw new UpstreamException(HttpStatus.BAD_GATEWAY,
                    "Token alınamadı: yanıtta access_token yok (JSON bekleniyordu)");
        }
        String tokenType = text(json, "token_type");
        // Bearer dışındaki tipler (ör. "mac") başka bir imzalama yöntemi ister; desteklemiyoruz.
        if (tokenType != null && !tokenType.equalsIgnoreCase("Bearer")) {
            throw new UpstreamException(HttpStatus.BAD_GATEWAY,
                    "Token alınamadı: desteklenmeyen token tipi (yalnızca Bearer)");
        }

        Long expiresIn = seconds(json.get("expires_in"));
        Instant now = clock.instant();
        Duration lifetime = expiresIn == null ? DEFAULT_LIFETIME : Duration.ofSeconds(expiresIn);
        // Ömrü çok kısa token'larda (≤ 2×pay) payın yerine ömrün yarısını bekleriz; yoksa hiç kullanılamazdı.
        Duration margin = lifetime.compareTo(EXPIRY_MARGIN.multipliedBy(2)) > 0 ? EXPIRY_MARGIN : lifetime.dividedBy(2);
        return new AccessToken(accessToken, expiresIn, text(json, "scope"), now.plus(lifetime.minus(margin)));
    }

    private JsonNode readJson(byte[] body) {
        if (body.length == 0) {
            return null;
        }
        try {
            JsonNode node = jsonMapper.readTree(body);
            return node.isObject() ? node : null;
        } catch (JacksonException e) {
            return null;
        }
    }

    private static String text(JsonNode json, String field) {
        JsonNode node = json.get(field);
        return node != null && node.isString() ? node.asString() : null;
    }

    // expires_in standartta sayıdır; bazı sunucular "3600" gibi metin gönderir, ikisini de kabul ediyoruz.
    private static Long seconds(JsonNode node) {
        if (node == null) {
            return null;
        }
        long value;
        if (node.isNumber()) {
            value = node.asLong();
        } else if (node.isString() && node.asString().matches("\\d{1,9}")) {
            value = Long.parseLong(node.asString());
        } else {
            return null;
        }
        return value > 0 ? value : null;
    }

    private static String fingerprint(Environment environment) {
        return environment.getAuthTokenUrl() + "\n" + environment.getAuthUsername() + "\n"
                + environment.getAuthScope() + "\n" + environment.getAuthSecretEncrypted();
    }

    private static String formEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
