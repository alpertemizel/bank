package com.demir.testhub.history;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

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
     *
     * Son koşul yetki: kullanıcı, çalıştırmanın dokunduğu API'lerin HEPSİNİ görebilmeli ("görmediği hiçbiri yok").
     * Süzme burada, sorguda yapılır; Java'da sonradan yapılsa sayfa boyları ve toplam sayı yanlış çıkardı.
     *
     * @param all     sistem yöneticisi: yetki süzmesi yok
     * @param visible görebildiği API'ler (bkz. ProjectScope.idsForQuery)
     */
    @Query("""
            select r from RunRecord r
            where (:projectId is null or :projectId member of r.projectIds)
              and (:kind is null or r.kind = :kind)
              and (:targetId is null or r.targetId = :targetId)
              and (:status is null or r.status = :status)
              and (:all = true or (r.projectIds is not empty and not exists (
                    select 1 from RunRecord x join x.projectIds p where x.id = r.id and p not in :visible)))
            """)
    Page<RunRecord> search(@Param("projectId") Long projectId, @Param("kind") RunKind kind,
                           @Param("targetId") Long targetId, @Param("status") RunStatus status,
                           @Param("all") boolean all, @Param("visible") Collection<Long> visible, Pageable pageable);

    /**
     * Açılışta önceki çalışmadan "RUNNING" kalan kayıtları INTERRUPTED yapar (bkz. RunHistoryService). V25'teki kısmi
     * dizin (yalnızca RUNNING satırları) sayesinde tablo büyük olsa da hızlıdır.
     *
     * @return değişen satır sayısı
     */
    @Modifying
    @Query("update RunRecord r set r.status = com.demir.testhub.history.RunStatus.INTERRUPTED "
            + "where r.status = com.demir.testhub.history.RunStatus.RUNNING")
    int interruptRunning();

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

    // --- Anlık görüntü (run_snapshot, V24) ---
    // Ayrı bir entity yok: kopya yalnızca bir kez yazılır (INSERT) ve bütün olarak okunur. Bunun için doğrudan SQL
    // (nativeQuery) yeterli. CAST(... AS jsonb): metni JSONB sütununa yazar. PostgreSQL'in kısa yazımı "::jsonb"
    // burada kullanılamıyor; Spring ":ad" biçimini parametre sanar.

    @Modifying
    @Query(value = "insert into run_snapshot (run_id, content) values (:runId, cast(:content as jsonb))",
            nativeQuery = true)
    void insertSnapshot(@Param("runId") long runId, @Param("content") String content);

    /** Kopyanın JSON metni; kopya yoksa (V24'ten önceki çalıştırma) boş. */
    @Query(value = "select cast(content as text) from run_snapshot where run_id = :runId", nativeQuery = true)
    Optional<String> findSnapshot(@Param("runId") long runId);

    /**
     * Aynı testin/senaryonun/takımın, verilen çalıştırmadan hemen önceki ve kopyası olan çalıştırması. Sıra geçmiş
     * listesiyle aynı: başlangıç zamanı, eşitse id. Yoksa boş. Yalnızca kalan testlerin çalıştığı tekrarlar (partial)
     * atlanır: onlarla karşılaştırınca çalışmayan testlerin hepsi "sonradan eklendi" görünürdü.
     */
    @Query(value = """
            select r.id from run_record r
            join run_snapshot s on s.run_id = r.id
            where r.kind = :kind and r.target_id = :targetId and not r.partial
              and (r.started_at < :startedAt or (r.started_at = :startedAt and r.id < :runId))
            order by r.started_at desc, r.id desc
            limit 1
            """, nativeQuery = true)
    Optional<Long> findPreviousWithSnapshot(@Param("kind") String kind, @Param("targetId") long targetId,
                                            @Param("startedAt") Instant startedAt, @Param("runId") long runId);
}
