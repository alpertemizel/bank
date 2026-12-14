package com.demir.testhub.history;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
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

    /**
     * Toplu silme: tek bir "DELETE ... WHERE started_at < ?" sorgusu. Spring Data'nın deleteAll... metotları
     * önce satırları tek tek okuyup sonra tek tek silerdi; binlerce büyük JSON satırı için gereksiz yük.
     * @Modifying: bu @Query'nin SELECT değil, veriyi değiştiren bir sorgu olduğunu söyler.
     *
     * @return silinen satır sayısı
     */
    @Modifying
    @Query("delete from RunRecord r where r.startedAt < :cutoff")
    int deleteStartedBefore(@Param("cutoff") Instant cutoff);
}
