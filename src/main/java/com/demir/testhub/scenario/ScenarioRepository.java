package com.demir.testhub.scenario;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** scenario tablosuna erişim. Senaryolar projeye ait olmadığı için (V14) adlar tüm sistemde tekil. */
public interface ScenarioRepository extends JpaRepository<Scenario, Long> {

    List<Scenario> findAllByOrderByName();

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);

    // run_schedule başka bir paketin (schedule) tablosu; schedule zaten scenario'yu kullandığı için iki yönlü
    // bağımlılık olmasın diye düz SQL ile soruyoruz (bkz. TestSuiteRepository.isUsedInSchedule).
    @Query(value = "SELECT EXISTS (SELECT 1 FROM run_schedule WHERE scenario_id = :id)", nativeQuery = true)
    boolean isUsedInSchedule(@Param("id") Long id);
}
