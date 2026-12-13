package com.demir.testhub.scenario;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** scenario tablosuna erişim. Metot adları TestCaseRepository'dekilerle aynı mantıkta. */
public interface ScenarioRepository extends JpaRepository<Scenario, Long> {

    List<Scenario> findAllByProjectIdOrderByName(Long projectId);

    Optional<Scenario> findByIdAndProjectId(Long id, Long projectId);

    boolean existsByProjectIdAndName(Long projectId, String name);

    boolean existsByProjectIdAndNameAndIdNot(Long projectId, String name, Long id);
}
