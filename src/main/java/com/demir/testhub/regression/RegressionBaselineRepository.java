package com.demir.testhub.regression;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RegressionBaselineRepository extends JpaRepository<RegressionBaseline, Long> {

    Optional<RegressionBaseline> findByTestCaseIdAndEnvironmentId(Long testCaseId, Long environmentId);

    // "join fetch": ortamı da aynı sorguda getirir; listede her satır için ortam adına ayrı sorgu atılmaz.
    @Query("select b from RegressionBaseline b join fetch b.environment e "
            + "where b.testCase.id = :testCaseId order by e.name")
    List<RegressionBaseline> findAllByTestCaseId(@Param("testCaseId") Long testCaseId);

    /**
     * İlk referansı ekler; o test ve ortam için zaten bir referans varsa HİÇBİR ŞEY yapmaz.
     *
     * Aynı test aynı anda iki kez çalışabilir (ör. bir takım ve tek başına). "Önce bak, yoksa ekle" yazsaydık
     * ikisi de "yok" görüp eklemeye çalışırdı ve ikincisi UNIQUE kısıtına takılıp hata verirdi.
     * PostgreSQL'in "ON CONFLICT DO NOTHING"i bu yarışı veritabanında çözer: ikinci ekleme sessizce atlanır.
     * JPQL'de bu yazım olmadığı için "native" (düz SQL) sorgu.
     *
     * @return eklenen satır sayısı: 1 = bu çağrı referansı oluşturdu, 0 = zaten vardı
     */
    @Modifying
    @Query(value = """
            insert into regression_baseline
                (test_case_id, environment_id, status, content_type, body, source_run_id, captured_at)
            values (:testCaseId, :environmentId, :status, :contentType, :body, null, :capturedAt)
            on conflict (test_case_id, environment_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("testCaseId") Long testCaseId, @Param("environmentId") Long environmentId,
                       @Param("status") int status, @Param("contentType") String contentType,
                       @Param("body") String body, @Param("capturedAt") Instant capturedAt);
}
