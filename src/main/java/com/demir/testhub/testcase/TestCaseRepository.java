package com.demir.testhub.testcase;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** test_case tablosuna erişim. Metot adları EnvironmentRepository'dekilerle aynı mantıkta. */
public interface TestCaseRepository extends JpaRepository<TestCase, Long> {

    List<TestCase> findAllByProjectIdOrderByName(Long projectId);

    Optional<TestCase> findByIdAndProjectId(Long id, Long projectId);

    boolean existsByProjectIdAndName(Long projectId, String name);

    boolean existsByProjectIdAndNameAndIdNot(Long projectId, String name, Long id);
}
