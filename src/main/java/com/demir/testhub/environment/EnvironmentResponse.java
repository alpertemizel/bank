package com.demir.testhub.environment;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * API'nin dışarıya döndüğü ortam görünümü.
 * Project nesnesinin tamamı yerine sadece projectId dönüyoruz; istemci projeyi isterse ayrıca çeker.
 * credential: kimlik bilgisinin maskeli özeti (yoksa null). Sırrın kendisi asla dönmez.
 * variables: ortam değişkenleri (V19), ada göre sıralı. Gizli olanların değeri dönmez (null).
 *
 * Not: variables tembel (LAZY) yüklenir; from() bir transaction içinde çağrılmalı (servisler öyle yapıyor).
 */
public record EnvironmentResponse(
        Long id,
        Long projectId,
        String name,
        String baseUrl,
        CredentialSummary credential,
        List<Variable> variables,
        Instant createdAt,
        Instant updatedAt
) {

    /** @param value gizliyse null: değer şifreli saklanır ve hiçbir yanıtta görünmez */
    public record Variable(String name, boolean secret, String value) {
    }

    static EnvironmentResponse from(Environment environment) {
        return new EnvironmentResponse(
                environment.getId(),
                // LAZY ilişkide getId() çağırmak veritabanına ek sorgu atmaz; id zaten bilinir.
                environment.getProject().getId(),
                environment.getName(),
                environment.getBaseUrl(),
                CredentialSummary.from(environment),
                // Ada göre sıralı (büyük/küçük harf farkı gözetmeden). Kaydedince dönen liste istek sırasındadır;
                // @OrderBy yalnızca veritabanından okurken sıralar. Burada sıralayınca ikisi aynı görünür.
                environment.getVariables().stream()
                        .sorted(Comparator.comparing(EnvironmentVariable::name, String.CASE_INSENSITIVE_ORDER))
                        .map(v -> new Variable(v.name(), v.secret(), v.secret() ? null : v.value()))
                        .toList(),
                environment.getCreatedAt(),
                environment.getUpdatedAt()
        );
    }
}
