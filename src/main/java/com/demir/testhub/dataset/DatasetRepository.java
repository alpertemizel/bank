package com.demir.testhub.dataset;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/** dataset tablosuna erişim. Adlar tüm sistemde tekil (veri seti projeye ait değil). */
public interface DatasetRepository extends JpaRepository<Dataset, Long> {

    List<Dataset> findAllByOrderByName();

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);

    /**
     * Veri setini kullanan senaryolar. "scenario" başka bir paketin (scenario) tablosu; scenario paketi zaten
     * bu paketi kullandığı için iki yönlü bağımlılık olmasın diye düz SQL ile soruyoruz
     * (bkz. ScenarioRepository.isUsedInSchedule).
     *
     * Dönüş tipi bir "interface projection": Spring Data her satır için bu arayüzü uygulayan bir nesne üretir,
     * getter adları SQL'deki sütun takma adlarıyla (AS "datasetId") eşleşir.
     */
    @Query(value = """
            SELECT s.dataset_id AS "datasetId", s.name AS "scenarioName"
            FROM scenario s
            WHERE s.dataset_id IN (:ids)
            ORDER BY s.name
            """, nativeQuery = true)
    List<Usage> findUsages(@Param("ids") Collection<Long> ids);

    interface Usage {
        Long getDatasetId();

        String getScenarioName();
    }
}
