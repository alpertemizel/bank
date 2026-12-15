package com.demir.testhub.project;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Project tablosuna erişim. JpaRepository; save, findById, findAll, deleteById gibi
 * metotları hazır verir. Gövdesini yazmadığımız metotların SQL'ini Spring, metot adından üretir.
 */
public interface ProjectRepository extends JpaRepository<Project, Long> {

    // SELECT EXISTS(... WHERE name = ?) — "bu isimde proje var mı?" kontrolü için.
    boolean existsByName(String name);

    // Güncellemede: "bu isim, güncellenen proje DIŞINDA başka bir projede var mı?"
    boolean existsByNameAndIdNot(String name, Long id);

    // Başka paketlerin tabloları (senaryo adımları, takım testleri, zamanlama ortamları): project paketi onları
    // tanımasın diye düz SQL (bkz. TestSuiteRepository.isUsedInSchedule).
    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM test_case tc
                WHERE tc.project_id = :id
                  AND (EXISTS (SELECT 1 FROM scenario_step s WHERE s.test_case_id = tc.id)
                       OR EXISTS (SELECT 1 FROM test_suite_item i WHERE i.test_case_id = tc.id))
            )
            """, nativeQuery = true)
    boolean hasTestsInScenarioOrSuite(@Param("id") Long id);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM run_schedule_environment WHERE project_id = :id)", nativeQuery = true)
    boolean hasEnvironmentsInSchedule(@Param("id") Long id);
}
