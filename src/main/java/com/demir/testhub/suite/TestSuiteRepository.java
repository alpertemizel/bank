package com.demir.testhub.suite;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** test_suite tablosuna erişim. Takımlar projeye ait olmadığı için (V14) adlar tüm sistemde tekil. */
public interface TestSuiteRepository extends JpaRepository<TestSuite, Long> {

    List<TestSuite> findAllByOrderByName();

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);

    // run_schedule başka bir paketin (schedule) tablosu. suite paketi schedule paketini tanımasın diye
    // (schedule zaten suite'i kullanıyor; iki yönlü bağımlılık istemiyoruz) düz SQL ile soruyoruz.
    @Query(value = "SELECT EXISTS (SELECT 1 FROM run_schedule WHERE suite_id = :id)", nativeQuery = true)
    boolean isUsedInSchedule(@Param("id") Long id);
}
