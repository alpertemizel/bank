package com.demir.testhub.history;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * run_record tablosuna erişim.
 *
 * Pageable / Page: "sayfalama". Geçmiş zamanla binlerce satır olur; hepsini tek seferde göndermek yerine
 * "0. sayfa, 20 kayıt, en yeni önce" gibi bir dilim isteriz. Spring Data, metoda Pageable parametresi
 * eklenince sorguya LIMIT/OFFSET ve ORDER BY'ı kendisi ekler, toplam sayıyı da ayrı bir COUNT ile bulur.
 */
public interface RunRecordRepository extends JpaRepository<RunRecord, Long> {

    /**
     * run_record tablosunun id dizisinden (sequence) bir sonraki numara. BIGSERIAL sütunun dizisinin adını
     * pg_get_serial_sequence bulur. nextval aynı numarayı iki kez vermez; iki çalıştırma aynı anda başlasa da çakışmaz.
     * @Transactional (salt okunur DEĞİL): Spring Data sorgu metotlarını varsayılan olarak salt okunur transaction'da
     * çalıştırır; nextval() orada hata verir.
     */
    @Transactional
    @Query(value = "select nextval(pg_get_serial_sequence('run_record', 'id'))", nativeQuery = true)
    long nextId();

    /**
     * Filtrelerin hepsi isteğe bağlı: null verilen filtre uygulanmaz.
     * ":projectId member of r.projectIds": çalıştırmanın dokunduğu projeler arasında bu proje var mı
     * (run_record_project tablosuna bakan bir alt sorguya çevrilir).
     */
    @Query("""
            select r from RunRecord r
            where (:projectId is null or :projectId member of r.projectIds)
              and (:kind is null or r.kind = :kind)
              and (:targetId is null or r.targetId = :targetId)
            """)
    Page<RunRecord> search(@Param("projectId") Long projectId, @Param("kind") RunKind kind,
                           @Param("targetId") Long targetId, Pageable pageable);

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
