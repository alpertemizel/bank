package com.demir.testhub.apispec;

import com.demir.testhub.common.BadRequestException;
import io.swagger.parser.OpenAPIParser;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * OpenAPI dosyasının metnini okuyup içinden başlık, sürüm ve endpoint listesini çıkarır.
 * Veritabanıyla işi yok; sadece "metin → Java nesnesi" dönüşümü yapar. Bu yüzden servisten ayrı
 * bir sınıf: tek başına okunması ve test edilmesi kolay.
 *
 * Asıl okuma işini swagger-parser kütüphanesi yapar. OpenAPIParser hem OpenAPI 3.x hem de
 * eski Swagger 2.0 dosyalarını kabul eder (2.0'ı otomatik olarak 3.x modeline çevirir);
 * JSON ve YAML'ı da kendisi ayırt eder.
 */
@Component
public class OpenApiSpecParser {

    /** Parse sonucu: servis bunu entity'lere çevirip kaydeder. */
    public record ParsedSpec(String title, String version, List<ParsedEndpoint> endpoints) {
    }

    public record ParsedEndpoint(String httpMethod, String path, String operationId,
                                 String summary, String tag, boolean deprecated) {
    }

    public ParsedSpec parse(String content) {
        ParseOptions options = new ParseOptions();
        // GÜVENLİK: resolve=false → dosyadaki dış referansları ("$ref": "http://...") takip ETME.
        // Takip etseydik, kötü niyetli bir dosya sunucumuzu iç ağdaki herhangi bir adrese
        // istek atmaya zorlayabilirdi (SSRF). Dosya içindeki "#/components/..." referansları
        // zaten dosyanın kendisinde olduğu için onlara ihtiyaç yok.
        options.setResolve(false);

        SwaggerParseResult result = new OpenAPIParser().readContents(content, null, options);
        OpenAPI openApi = result.getOpenAPI();

        // Dosya hiç okunamadıysa (JSON/YAML nesnesi bile değilse) kütüphanenin mesajları anlaşılmaz
        // oluyor ("attribute  is not of type `object`"); o durumda sade bir mesaj veriyoruz.
        if (openApi == null) {
            throw new BadRequestException("Dosya JSON veya YAML biçiminde bir OpenAPI/Swagger tanımı değil");
        }
        // Okunabildi ama eksikleri var: burada kütüphanenin mesajları işe yarar (ör. "attribute info is missing").
        if (openApi.getInfo() == null || isBlank(openApi.getInfo().getTitle())) {
            throw new BadRequestException("Dosya geçerli bir OpenAPI/Swagger tanımı değil" + describe(result.getMessages()));
        }
        if (openApi.getPaths() == null || openApi.getPaths().isEmpty()) {
            throw new BadRequestException("Tanımda hiç endpoint (paths) yok");
        }

        List<ParsedEndpoint> endpoints = new ArrayList<>();
        // getPaths(): path → PathItem. Bir PathItem aynı path'in tüm method'larını tutar
        // (ör. /payments için GET ve POST).
        for (Map.Entry<String, PathItem> pathEntry : openApi.getPaths().entrySet()) {
            String path = pathEntry.getKey();
            if (path.length() > 500) {
                throw new BadRequestException("Path 500 karakterden uzun: " + path.substring(0, 50) + "…");
            }
            // readOperationsMap(): bu path'teki method → Operation eşlemesi.
            for (Map.Entry<PathItem.HttpMethod, Operation> opEntry : pathEntry.getValue().readOperationsMap().entrySet()) {
                Operation operation = opEntry.getValue();
                String tag = operation.getTags() == null || operation.getTags().isEmpty()
                        ? null : operation.getTags().getFirst();
                endpoints.add(new ParsedEndpoint(
                        opEntry.getKey().name(),             // "GET", "POST", ...
                        path,
                        truncate(operation.getOperationId(), 200),
                        truncate(operation.getSummary(), 500),
                        truncate(tag, 100),
                        Boolean.TRUE.equals(operation.getDeprecated())
                ));
            }
        }

        if (endpoints.isEmpty()) {
            throw new BadRequestException("Tanımda hiç endpoint (paths) yok");
        }

        return new ParsedSpec(
                truncate(openApi.getInfo().getTitle().trim(), 200),
                truncate(openApi.getInfo().getVersion(), 50),
                endpoints
        );
    }

    /** Kütüphanenin hata mesajlarından ilk birkaçını kullanıcıya gösterilecek metne ekler. */
    private static String describe(List<String> messages) {
        if (messages == null || messages.isEmpty()) {
            return "";
        }
        return ": " + String.join("; ", messages.stream().limit(3).toList());
    }

    /** Ekranda gösterilen alanlar tablo sütunundan uzunsa kes; spec'i bu yüzden reddetmeye değmez. */
    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
