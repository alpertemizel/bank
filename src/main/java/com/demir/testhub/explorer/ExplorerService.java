package com.demir.testhub.explorer;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.environment.AuthHeader;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentCredentialService;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.OutboundHttpClient;
import com.demir.testhub.outbound.OutboundRequest;
import com.demir.testhub.outbound.OutboundResponse;
import com.demir.testhub.outbound.UrlGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * API Explorer: kullanıcının elle oluşturduğu bir isteği seçili ortama gönderir, yanıtı maskeleyip döner.
 *
 * Adımlar:
 * 1. Ortamı bul (proje + ortam eşleşmeli, değilse 404).
 * 2. URL'yi kur: ortamın base URL'i + path şablonu + path/query parametreleri (kodlanmış).
 * 3. Başlıkları doğrula, ortamın kimlik bilgisini ekle.
 * 4. OutboundHttpClient ile gönder (SSRF, süre, boyut sınırları orada).
 * 5. Yanıtı metne çevir ve maskele.
 *
 * Bilerek @Transactional DEĞİL: hedef API 30 saniye bekletebilir. Transaction açık kalsaydı o süre
 * boyunca bir veritabanı bağlantısı boşuna kilitli kalırdı. Ortamı okuyan servis kendi kısa
 * transaction'ını açıp kapatıyor.
 */
@Service
public class ExplorerService {

    private static final Logger log = LoggerFactory.getLogger(ExplorerService.class);

    // TRACE: sunucuya gelen isteği aynen geri yansıtır; başlıklardaki token'ları görünür kılmak için kullanılabilir.
    private static final Set<String> ALLOWED_METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS");
    // HTTP "token" kuralı (RFC 9110): başlık adında boşluk, ":" veya satır sonu olamaz.
    private static final Pattern HEADER_NAME = Pattern.compile("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$");
    // HTTP istemcisinin kendisinin yönettiği başlıklar; elle yazılırlarsa istek bozulur.
    private static final Set<String> FORBIDDEN_HEADERS = Set.of("host", "content-length", "transfer-encoding", "connection");
    // Path şablonundaki {paymentId} gibi parçalar.
    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{([^{}/]+)}");

    private final EnvironmentService environmentService;
    private final EnvironmentCredentialService credentialService;
    private final UrlGuard urlGuard;
    private final OutboundHttpClient httpClient;

    public ExplorerService(EnvironmentService environmentService, EnvironmentCredentialService credentialService,
                           UrlGuard urlGuard, OutboundHttpClient httpClient) {
        this.environmentService = environmentService;
        this.credentialService = credentialService;
        this.urlGuard = urlGuard;
        this.httpClient = httpClient;
    }

    public ExplorerResponse send(Long projectId, ExplorerRequest request) {
        Environment environment = environmentService.getEnvironment(projectId, request.environmentId());

        String method = request.method().trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_METHODS.contains(method)) {
            throw new BadRequestException("Desteklenmeyen HTTP method: " + method);
        }
        String body = request.body() == null || request.body().isEmpty() ? null : request.body();
        if (body != null && (method.equals("GET") || method.equals("HEAD"))) {
            throw new BadRequestException(method + " isteğinde gövde gönderilemez");
        }

        URI uri = buildUri(environment.getBaseUrl(), request);
        // Erken kontrol: allowlist dışındaysa bağlantı denemeden 400 dön. Asıl IP kontrolü bağlanırken yapılır.
        urlGuard.validate(uri.toString());

        List<HttpHeader> headers = validateHeaders(request.headers());
        Optional<AuthHeader> auth = credentialService.authHeader(environment);
        // Kullanıcı aynı başlığı elle yazdıysa onunki geçerli: ör. bilerek yanlış token ile "401 dönüyor mu?" denemesi.
        auth.filter(a -> !hasHeader(headers, a.name()))
                .ifPresent(a -> headers.add(new HttpHeader(a.name(), a.value())));
        if (body != null && !hasHeader(headers, HttpHeaders.CONTENT_TYPE)) {
            headers.add(new HttpHeader(HttpHeaders.CONTENT_TYPE, "application/json"));
        }

        OutboundResponse response = httpClient.send(new OutboundRequest(method, uri, headers, body));

        // Log'a query ve parametre değerlerini yazmıyoruz (kart no, TCKN olabilir); path şablonu yeterli.
        log.info("Explorer: proje={} ortam={} {} {}{} -> {} ({} ms)", projectId, environment.getName(), method,
                environment.getBaseUrl(), request.path(), response.status(), response.durationMs());

        SecretMasker masker = new SecretMasker(
                auth.map(AuthHeader::name).orElse(null),
                auth.map(AuthHeader::secrets).orElse(List.of()));
        String contentType = response.firstHeader(HttpHeaders.CONTENT_TYPE);
        boolean binary = response.body().length > 0 && !isTextual(contentType);
        String text = binary ? null : new String(response.body(), charsetOf(contentType));

        return new ExplorerResponse(
                response.status(),
                response.reason(),
                response.durationMs(),
                method,
                masker.maskText(uri.toString()),
                masker.maskHeaders(headers),
                masker.maskHeaders(response.headers()),
                contentType,
                masker.maskText(text),
                response.body().length,
                response.truncated(),
                binary);
    }

    /**
     * base URL + path şablonu + parametreler → kodlanmış (encoded) URL.
     *
     * Kodlama (URL encoding): URL'de özel anlamı olan karakterler (/, ?, &, boşluk...) değerlerin içinde
     * geçerse %2F, %3F gibi yazılır. Ör. paymentId = "a/b" → /payments/a%2Fb. Kodlamasaydık
     * kullanıcı bir parametre değeriyle path'in yapısını değiştirebilirdi.
     *
     * UriComponentsBuilder: Spring'in URL kurma aracı. encode() + buildAndExpand(): önce şablonu kodlar,
     * sonra {degisken} yerlerine değerleri koyarken onları da sıkı biçimde kodlar.
     */
    private URI buildUri(String baseUrl, ExplorerRequest request) {
        String path = request.path().trim();
        if (!path.startsWith("/")) {
            throw new BadRequestException("Path '/' ile başlamalı");
        }
        if (path.contains("?") || path.contains("#")) {
            throw new BadRequestException("Path içinde '?' veya '#' olamaz; query parametrelerini ayrıca girin");
        }
        if (path.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            throw new BadRequestException("Path boşluk veya kontrol karakteri içeremez");
        }

        Map<String, Object> variables = new HashMap<>();
        Matcher matcher = PATH_VARIABLE.matcher(path);
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = request.pathParams().get(name);
            if (value == null || value.isBlank()) {
                throw new BadRequestException("Path parametresi eksik: " + name);
            }
            variables.put(name, value);
        }

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl).path(path);
        // Query parametrelerinin ad ve değerlerini de şablon değişkeni olarak veriyoruz. Doğrudan yazsaydık
        // değer içindeki "{" ve "}" şablon sanılır, "&" gibi karakterler de yeterince sıkı kodlanmazdı.
        List<ExplorerRequest.QueryParam> queryParams = request.queryParams();
        for (int i = 0; i < queryParams.size(); i++) {
            ExplorerRequest.QueryParam param = queryParams.get(i);
            if (param.name() == null || param.name().isBlank()) {
                throw new BadRequestException("Query parametresinin adı boş olamaz");
            }
            builder.queryParam("{__qn" + i + "}", "{__qv" + i + "}");
            variables.put("__qn" + i, param.name());
            variables.put("__qv" + i, param.value() == null ? "" : param.value());
        }

        URI uri;
        try {
            uri = builder.encode().buildAndExpand(variables).toUri();
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Geçersiz path: " + path);
        }
        // Ek güvence: ne yazılırsa yazılsın istek ortamın kendi host'una gitmeli.
        URI base = URI.create(baseUrl);
        if (!base.getHost().equalsIgnoreCase(uri.getHost()) || base.getPort() != uri.getPort()) {
            throw new BadRequestException("İstek yalnızca ortamın adresine gönderilebilir");
        }
        return uri;
    }

    /** Doğrulanmış başlıkların değiştirilebilir bir kopyası (kimlik bilgisi sonradan eklenecek). */
    private static List<HttpHeader> validateHeaders(List<HttpHeader> headers) {
        List<HttpHeader> result = new ArrayList<>();
        for (HttpHeader header : headers) {
            String name = header.name() == null ? "" : header.name().trim();
            String value = header.value() == null ? "" : header.value();
            if (!HEADER_NAME.matcher(name).matches()) {
                throw new BadRequestException("Geçersiz başlık adı: '" + name + "'");
            }
            if (FORBIDDEN_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                throw new BadRequestException("Bu başlık elle verilemez: " + name);
            }
            // Değerdeki satır sonu, isteğe sahte başlıklar eklemeye yarardı ("header injection").
            if (value.contains("\r") || value.contains("\n")) {
                throw new BadRequestException("Başlık değeri satır sonu içeremez: " + name);
            }
            result.add(new HttpHeader(name, value));
        }
        return result;
    }

    private static boolean hasHeader(List<HttpHeader> headers, String name) {
        return headers.stream().anyMatch(h -> h.name().equalsIgnoreCase(name));
    }

    // Content-Type'a göre gövde metin mi? Tip yoksa metin varsayıyoruz (çoğu test API'si JSON döner).
    private static boolean isTextual(String contentType) {
        if (contentType == null) {
            return true;
        }
        String type = contentType.toLowerCase(Locale.ROOT);
        return type.startsWith("text/") || type.contains("json") || type.contains("xml")
                || type.contains("javascript") || type.contains("yaml")
                || type.startsWith("application/x-www-form-urlencoded");
    }

    // "application/json; charset=ISO-8859-9" → ISO-8859-9. Belirtilmemişse veya tanınmıyorsa UTF-8.
    private static Charset charsetOf(String contentType) {
        if (contentType != null) {
            for (String part : contentType.split(";")) {
                String p = part.trim();
                if (p.toLowerCase(Locale.ROOT).startsWith("charset=")) {
                    try {
                        return Charset.forName(p.substring("charset=".length()).replace("\"", "").trim());
                    } catch (IllegalArgumentException ignored) {
                        // Tanınmayan karakter seti: UTF-8 ile devam.
                    }
                }
            }
        }
        return StandardCharsets.UTF_8;
    }
}
