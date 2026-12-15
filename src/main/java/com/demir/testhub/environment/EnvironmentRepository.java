package com.demir.testhub.environment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Environment tablosuna erişim.
 *
 * Metot adlarındaki "ProjectId", Spring Data için "project.id" demektir:
 * Environment'ın project alanının id'si. Yani SQL'de "WHERE project_id = ?".
 */
public interface EnvironmentRepository extends JpaRepository<Environment, Long> {

    // Bir projenin tüm ortamları, isme göre sıralı.
    List<Environment> findAllByProjectIdOrderByName(Long projectId);

    // Ortamı hem kendi id'si hem proje id'si ile ara: /api/projects/1/environments/7 isteğinde
    // 7 numaralı ortam aslında 2 numaralı projeye aitse bulunamasın (404).
    Optional<Environment> findByIdAndProjectId(Long id, Long projectId);

    // Aynı projede aynı isimde ortam var mı? (Tablodaki UNIQUE (project_id, name) kuralı.)
    boolean existsByProjectIdAndName(Long projectId, String name);

    // Güncellemede: güncellenen ortam DIŞINDA aynı projede bu isim var mı?
    boolean existsByProjectIdAndNameAndIdNot(Long projectId, String name, Long id);

    // Ortamı kullanan bir zamanlama var mı? (run_schedule_environment, schedule paketinin tablosu;
    // bkz. TestSuiteRepository.)
    @Query(value = "SELECT EXISTS (SELECT 1 FROM run_schedule_environment WHERE environment_id = :id)",
            nativeQuery = true)
    boolean isUsedInSchedule(@Param("id") Long id);
}
