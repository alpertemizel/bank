package com.demir.testhub.environment;

import java.time.Instant;

/**
 * API'nin dışarıya döndüğü ortam görünümü.
 * Project nesnesinin tamamı yerine sadece projectId dönüyoruz; istemci projeyi isterse ayrıca çeker.
 * credential: kimlik bilgisinin maskeli özeti (yoksa null). Sırrın kendisi asla dönmez.
 */
public record EnvironmentResponse(
        Long id,
        Long projectId,
        String name,
        String baseUrl,
        CredentialSummary credential,
        Instant createdAt,
        Instant updatedAt
) {

    static EnvironmentResponse from(Environment environment) {
        return new EnvironmentResponse(
                environment.getId(),
                // LAZY ilişkide getId() çağırmak veritabanına ek sorgu atmaz; id zaten bilinir.
                environment.getProject().getId(),
                environment.getName(),
                environment.getBaseUrl(),
                CredentialSummary.from(environment),
                environment.getCreatedAt(),
                environment.getUpdatedAt()
        );
    }
}
