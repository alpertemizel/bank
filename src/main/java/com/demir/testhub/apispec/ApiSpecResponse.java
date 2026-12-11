package com.demir.testhub.apispec;

import java.time.Instant;

/**
 * Spec'in dışarıya dönen özeti. Ham dosya içeriği (content) bilerek yok: büyük olabilir
 * ve ekranın ihtiyacı yok.
 */
public record ApiSpecResponse(
        Long id,
        Long projectId,
        String title,
        String version,
        String fileName,
        long endpointCount,
        Instant createdAt
) {

    static ApiSpecResponse from(ApiSpec spec, long endpointCount) {
        return new ApiSpecResponse(
                spec.getId(),
                spec.getProject().getId(),
                spec.getTitle(),
                spec.getVersion(),
                spec.getFileName(),
                endpointCount,
                spec.getCreatedAt()
        );
    }
}
