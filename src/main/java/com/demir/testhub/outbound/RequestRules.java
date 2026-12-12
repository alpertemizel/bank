package com.demir.testhub.outbound;

import com.demir.testhub.common.BadRequestException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Test edilen API'ye gidecek bir isteğin (method, path, parametreler, başlıklar, gövde) kuralları.
 *
 * API Explorer, test case kaydı ve test motoru aynı kuralları kullanır. Böylece Explorer'da
 * gönderilebilen bir istek test olarak da kaydedilebilir, kaydedilen test de aynı şekilde çalışır.
 *
 * Tüm metotlar static: sınıfın kendi durumu (alanı) yok, yalnızca girdiyi kontrol edip sonuç dönüyor.
 * Kural ihlalinde BadRequestException fırlatır; GlobalExceptionHandler bunu 400'e çevirir.
 */
public final class RequestRules {

    // TRACE: sunucuya gelen isteği aynen geri yansıtır; başlıklardaki token'ları görünür kılmak için kullanılabilir.
    public static final Set<String> ALLOWED_METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS");
    // HTTP "token" kuralı (RFC 9110): başlık adında boşluk, ":" veya satır sonu olamaz.
    private static final Pattern HEADER_NAME = Pattern.compile("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$");
    // HTTP istemcisinin kendisinin yönettiği başlıklar; elle yazılırlarsa istek bozulur.
    private static final Set<String> FORBIDDEN_HEADERS = Set.of("host", "content-length", "transfer-encoding", "connection");
    // Kimlik bilgisi taşıyan başlıklar. Kaydedilen test case'lerde düz metin durmasınlar diye yasak;
    // kimlik bilgisi ortamda şifreli tutulur ve çalıştırma anında eklenir.
    private static final Set<String> SECRET_HEADERS = Set.of("authorization", "proxy-authorization", "cookie");
    // Path şablonundaki {paymentId} gibi parçalar.
    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{([^{}/]+)}");

    // private constructor: bu sınıftan nesne üretilmesin (yalnızca static metotlar var).
    private RequestRules() {
    }

    /** " get " → "GET". İzin verilmeyen method → 400. */
    public static String normalizeMethod(String method) {
        String normalized = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_METHODS.contains(normalized)) {
            throw new BadRequestException("Desteklenmeyen HTTP method: " + normalized);
        }
        return normalized;
    }

    /** Boş gövde → null. GET/HEAD isteğinde gövde → 400. */
    public static String normalizeBody(String method, String body) {
        String normalized = body == null || body.isEmpty() ? null : body;
        if (normalized != null && (method.equals("GET") || method.equals("HEAD"))) {
            throw new BadRequestException(method + " isteğinde gövde gönderilemez");
        }
        return normalized;
    }

    /** Path şablonunun biçimini kontrol eder, baştaki/sondaki boşlukları atar. */
    public static String normalizePath(String path) {
        String trimmed = path == null ? "" : path.trim();
        if (!trimmed.startsWith("/")) {
            throw new BadRequestException("Path '/' ile başlamalı");
        }
        if (trimmed.contains("?") || trimmed.contains("#")) {
            throw new BadRequestException("Path içinde '?' veya '#' olamaz; query parametrelerini ayrıca girin");
        }
        if (trimmed.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            throw new BadRequestException("Path boşluk veya kontrol karakteri içeremez");
        }
        return trimmed;
    }

    /**
     * Path şablonundaki her {degisken} için değeri pathParams'tan alır. Eksik ya da boş değer → 400.
     * Şablonda geçmeyen fazla parametreler atılır. LinkedHashMap: path'teki sırayı korur.
     */
    public static Map<String, String> pathVariables(String path, Map<String, String> pathParams) {
        Map<String, String> result = new LinkedHashMap<>();
        Matcher matcher = PATH_VARIABLE.matcher(path);
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = pathParams == null ? null : pathParams.get(name);
            if (value == null || value.isBlank()) {
                throw new BadRequestException("Path parametresi eksik: " + name);
            }
            result.put(name, value);
        }
        return result;
    }

    /** Adı boş query parametresi → 400. Değer null ise "" olur. */
    public static List<QueryParam> normalizeQueryParams(List<QueryParam> queryParams) {
        List<QueryParam> result = new ArrayList<>();
        for (QueryParam param : queryParams == null ? List.<QueryParam>of() : queryParams) {
            if (param == null || param.name() == null || param.name().isBlank()) {
                throw new BadRequestException("Query parametresinin adı boş olamaz");
            }
            result.add(new QueryParam(param.name().trim(), param.value() == null ? "" : param.value()));
        }
        return result;
    }

    /** Doğrulanmış başlıkların değiştirilebilir bir kopyası (kimlik bilgisi sonradan eklenebilsin). */
    public static List<HttpHeader> normalizeHeaders(List<HttpHeader> headers) {
        List<HttpHeader> result = new ArrayList<>();
        for (HttpHeader header : headers == null ? List.<HttpHeader>of() : headers) {
            String name = header == null || header.name() == null ? "" : header.name().trim();
            String value = header == null || header.value() == null ? "" : header.value();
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

    /** Kaydedilecek isteklerde (test case) kimlik bilgisi başlığı olmamalı. */
    public static void rejectSecretHeaders(List<HttpHeader> headers) {
        for (HttpHeader header : headers) {
            if (SECRET_HEADERS.contains(header.name().toLowerCase(Locale.ROOT))) {
                throw new BadRequestException("'" + header.name() + "' başlığı kaydedilemez; kimlik bilgisini "
                        + "ortamın 'Kimlik bilgisi' ayarına girin (şifreli saklanır, çalıştırırken eklenir)");
            }
        }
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
    public static URI buildUri(String baseUrl, String path, Map<String, String> pathParams,
                               List<QueryParam> queryParams) {
        String normalizedPath = normalizePath(path);
        Map<String, Object> variables = new HashMap<>(pathVariables(normalizedPath, pathParams));

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl).path(normalizedPath);
        // Query parametrelerinin ad ve değerlerini de şablon değişkeni olarak veriyoruz. Doğrudan yazsaydık
        // değer içindeki "{" ve "}" şablon sanılır, "&" gibi karakterler de yeterince sıkı kodlanmazdı.
        List<QueryParam> params = normalizeQueryParams(queryParams);
        for (int i = 0; i < params.size(); i++) {
            builder.queryParam("{__qn" + i + "}", "{__qv" + i + "}");
            variables.put("__qn" + i, params.get(i).name());
            variables.put("__qv" + i, params.get(i).value());
        }

        URI uri;
        try {
            uri = builder.encode().buildAndExpand(variables).toUri();
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Geçersiz path: " + normalizedPath);
        }
        // Ek güvence: ne yazılırsa yazılsın istek ortamın kendi host'una gitmeli.
        URI base = URI.create(baseUrl);
        if (!base.getHost().equalsIgnoreCase(uri.getHost()) || base.getPort() != uri.getPort()) {
            throw new BadRequestException("İstek yalnızca ortamın adresine gönderilebilir");
        }
        return uri;
    }
}
