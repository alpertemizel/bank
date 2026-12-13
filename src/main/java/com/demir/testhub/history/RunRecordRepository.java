package com.demir.testhub.history;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * run_record tablosuna erişim.
 *
 * Pageable / Page: "sayfalama". Geçmiş zamanla binlerce satır olur; hepsini tek seferde göndermek yerine
 * "0. sayfa, 20 kayıt, en yeni önce" gibi bir dilim isteriz. Spring Data, metoda Pageable parametresi
 * eklenince sorguya LIMIT/OFFSET ve ORDER BY'ı kendisi ekler, toplam sayıyı da ayrı bir COUNT ile bulur.
 */
public interface RunRecordRepository extends JpaRepository<RunRecord, Long> {

    Page<RunRecord> findAllByProjectId(Long projectId, Pageable pageable);

    Page<RunRecord> findAllByProjectIdAndKind(Long projectId, RunKind kind, Pageable pageable);

    Page<RunRecord> findAllByProjectIdAndKindAndTargetId(Long projectId, RunKind kind, Long targetId,
                                                         Pageable pageable);

    Optional<RunRecord> findByIdAndProjectId(Long id, Long projectId);
}
