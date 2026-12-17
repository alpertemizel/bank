package com.demir.testhub.execution;

import com.demir.testhub.common.UpstreamException;
import com.demir.testhub.environment.AuthHeader;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentCredentialService;
import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.OutboundHttpClient;
import com.demir.testhub.outbound.OutboundRequest;
import com.demir.testhub.outbound.OutboundResponse;
import com.demir.testhub.outbound.RequestRules;
import com.demir.testhub.outbound.UrlGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Bir isteği seçili ortama gönderir. API Explorer ve test motoru aynı yolu kullanır, böylece
 * Explorer'da çalışan istek testte de aynı şekilde çalışır.
 *
 * Adımlar:
 * 1. URL'yi kur: ortamın base URL'i + path şablonu + path/query parametreleri (kodlanmış).
 * 2. Allowlist kontrolü (SSRF). Asıl IP kontrolü bağlanırken OutboundHttpClient'ta.
 * 3. Başlıkları doğrula, ortamın kimlik bilgisini ekle.
 * 4. Gönder (süre ve boyut sınırları OutboundHttpClient'ta).
 *
 * Hatalar: kural ihlali → BadRequestException; hedefe ulaşılamadı → UpstreamException.
 *
 * Bilerek @Transactional DEĞİL: hedef API 30 saniye bekletebilir. Transaction açık kalsaydı o süre
 * boyunca bir veritabanı bağlantısı boşuna kilitli kalırdı.
 */
@Service
public class RequestExecutor {

    private static final Logger log = LoggerFactory.getLogger(RequestExecutor.class);

    private final EnvironmentCredentialService credentialService;
    private final UrlGuard urlGuard;
    private final OutboundHttpClient httpClient;

    public RequestExecutor(EnvironmentCredentialService credentialService, UrlGuard urlGuard,
                           OutboundHttpClient httpClient) {
        this.credentialService = credentialService;
        this.urlGuard = urlGuard;
        this.httpClient = httpClient;
    }

    /**
     * @param extraSecrets ortamın kimlik bilgisi dışında maskelenecek değerler (ör. önceki adımdan çekilen token)
     */
    public Execution execute(Environment environment, RequestSpec spec, Collection<String> extraSecrets) {
        String method = RequestRules.normalizeMethod(spec.method());
        String body = RequestRules.normalizeBody(method, spec.body());

        URI uri = RequestRules.buildUri(environment.getBaseUrl(), spec.path(), spec.pathParams(), spec.queryParams());
        // Erken kontrol: allowlist dışındaysa bağlantı denemeden 400 dön.
        urlGuard.validate(uri.toString());

        List<HttpHeader> headers = RequestRules.normalizeHeaders(spec.headers());
        Optional<AuthHeader> auth;
        try {
            auth = credentialService.authHeader(environment);
        } catch (UpstreamException e) {
            // OAuth2 token isteği yanıtsız kaldıysa bile ASIL istek henüz gönderilmedi: sonuç belirsiz değil.
            throw new UpstreamException(e.getStatus(), e.getMessage());
        }
        // Kullanıcı aynı başlığı elle yazdıysa onunki geçerli: ör. bilerek yanlış token ile "401 dönüyor mu?" denemesi.
        auth.filter(a -> !hasHeader(headers, a.name()))
                .ifPresent(a -> headers.add(new HttpHeader(a.name(), a.value())));
        if (body != null && !hasHeader(headers, HttpHeaders.CONTENT_TYPE)) {
            headers.add(new HttpHeader(HttpHeaders.CONTENT_TYPE, "application/json"));
        }

        OutboundResponse response = httpClient.send(new OutboundRequest(method, uri, headers, body));

        // Log'a query ve parametre değerlerini yazmıyoruz (kart no, TCKN olabilir); path şablonu yeterli.
        log.info("İstek: ortam={} {} {}{} -> {} ({} ms)", environment.getName(), method,
                environment.getBaseUrl(), spec.path(), response.status(), response.durationMs());

        List<String> secrets = new ArrayList<>(auth.map(AuthHeader::secrets).orElse(List.of()));
        secrets.addAll(extraSecrets);
        SecretMasker masker = new SecretMasker(auth.map(AuthHeader::name).orElse(null), secrets);
        return new Execution(method, uri, headers, response, masker);
    }

    private static boolean hasHeader(List<HttpHeader> headers, String name) {
        return headers.stream().anyMatch(h -> h.name().equalsIgnoreCase(name));
    }
}
