package com.demir.testhub.suite;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** test_suite tablosuna erişim. Metot adları ScenarioRepository'dekilerle aynı mantıkta. */
public interface TestSuiteRepository extends JpaRepository<TestSuite, Long> {

    List<TestSuite> findAllByProjectIdOrderByName(Long projectId);

    Optional<TestSuite> findByIdAndProjectId(Long id, Long projectId);

    boolean existsByProjectIdAndName(Long projectId, String name);

    boolean existsByProjectIdAndNameAndIdNot(Long projectId, String name, Long id);
}
