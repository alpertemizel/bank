package com.demir.testhub.apispec;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ApiEndpointRepository extends JpaRepository<ApiEndpoint, Long> {

    // id sırası = spec dosyasındaki sıra (endpoint'leri dosyadaki sırayla kaydediyoruz).
    List<ApiEndpoint> findAllByApiSpecIdOrderById(Long apiSpecId);

    long countByApiSpecId(Long apiSpecId);

    // "ApiSpecProjectId" = apiSpec.project.id: endpoint'i, ait olduğu spec'in projesiyle birlikte ara.
    // Test case başka bir projenin endpoint'ine bağlanamasın diye.
    Optional<ApiEndpoint> findByIdAndApiSpecProjectId(Long id, Long projectId);
}
