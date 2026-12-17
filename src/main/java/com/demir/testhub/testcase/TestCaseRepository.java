package com.demir.testhub.testcase;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** test_case tablosuna erişim. Metot adları EnvironmentRepository'dekilerle aynı mantıkta. */
public interface TestCaseRepository extends JpaRepository<TestCase, Long> {

    List<TestCase> findAllByProjectIdOrderByName(Long projectId);

    Optional<TestCase> findByIdAndProjectId(Long id, Long projectId);


    // @Query + nativeQuery: metot adından üretilemeyen sorguyu düz SQL olarak yazıyoruz.
    // scenario_step bir entity değil (Scenario'nun @ElementCollection tablosu), bu yüzden SQL ile soruyoruz.
    @Query(value = "SELECT EXISTS (SELECT 1 FROM scenario_step WHERE test_case_id = :id)", nativeQuery = true)
    boolean isUsedInScenario(@Param("id") Long id);

    // Senaryoda "Sorgula" adımı (V22) olarak kullanılıyor mu? O adım testi tekrar tekrar gönderir.
    @Query(value = "SELECT EXISTS (SELECT 1 FROM scenario_step WHERE test_case_id = :id AND step_type = 'POLL')",
            nativeQuery = true)
    boolean isUsedInPollStep(@Param("id") Long id);

    // test_suite_item de TestSuite'in @ElementCollection tablosu.
    @Query(value = "SELECT EXISTS (SELECT 1 FROM test_suite_item WHERE test_case_id = :id)", nativeQuery = true)
    boolean isUsedInSuite(@Param("id") Long id);

    boolean existsByProjectIdAndName(Long projectId, String name);

    boolean existsByProjectIdAndNameAndIdNot(Long projectId, String name, Long id);
}
