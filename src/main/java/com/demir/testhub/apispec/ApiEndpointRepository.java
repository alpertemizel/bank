package com.demir.testhub.apispec;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ApiEndpointRepository extends JpaRepository<ApiEndpoint, Long> {

    // id sırası = spec dosyasındaki sıra (endpoint'leri dosyadaki sırayla kaydediyoruz).
    List<ApiEndpoint> findAllByApiSpecIdOrderById(Long apiSpecId);

    long countByApiSpecId(Long apiSpecId);
}
