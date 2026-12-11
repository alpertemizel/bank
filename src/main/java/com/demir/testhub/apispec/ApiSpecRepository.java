package com.demir.testhub.apispec;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ApiSpecRepository extends JpaRepository<ApiSpec, Long> {

    /**
     * Projenin spec'lerini, her birinin endpoint sayısıyla birlikte TEK sorguda getirir.
     *
     * @Query ile JPQL yazıyoruz. JPQL, SQL'e benzer ama tablo yerine entity ve alan adlarıyla çalışır
     * (api_spec değil ApiSpec, project_id değil s.project.id).
     *
     * "select new ...ApiSpecResponse(...)": sonucu entity olarak değil doğrudan DTO olarak üretir.
     * İki faydası var: (1) büyük "content" sütunu hiç okunmaz, (2) her spec için ayrı bir
     * "kaç endpoint var?" sorgusu atmayız (buna "N+1 sorgu problemi" denir).
     */
    @Query("""
            select new com.demir.testhub.apispec.ApiSpecResponse(
                s.id, s.project.id, s.title, s.version, s.fileName, count(e), s.createdAt)
            from ApiSpec s
            left join ApiEndpoint e on e.apiSpec = s
            where s.project.id = :projectId
            group by s.id, s.project.id, s.title, s.version, s.fileName, s.createdAt
            order by s.title
            """)
    List<ApiSpecResponse> findSummariesByProjectId(Long projectId);

    Optional<ApiSpec> findByIdAndProjectId(Long id, Long projectId);

    boolean existsByProjectIdAndTitle(Long projectId, String title);
}
