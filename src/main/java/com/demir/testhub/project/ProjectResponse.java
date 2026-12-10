package com.demir.testhub.project;

import java.time.Instant;

/**
 * API'nin dışarıya döndüğü proje görünümü (Java → JSON).
 * Entity'yi doğrudan döndürmeyiz: böylece tabloya eklenen her alan (ileride ör. gizli bir alan)
 * kendiliğinden API'ye sızmaz; dışarıya ne çıkacağına bu record karar verir.
 */
public record ProjectResponse(
        Long id,
        String name,
        String description,
        Instant createdAt,
        Instant updatedAt
) {

    /** Entity → DTO dönüşümü. "static factory" metodu: new yerine ProjectResponse.from(p) diye çağrılır. */
    static ProjectResponse from(Project project) {
        return new ProjectResponse(
                project.getId(),
                project.getName(),
                project.getDescription(),
                project.getCreatedAt(),
                project.getUpdatedAt()
        );
    }
}
