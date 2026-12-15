package com.demir.testhub.schedule;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** run_schedule tablosuna erişim. Zamanlamalar projeye ait olmadığı için (V14) adlar tüm sistemde tekil. */
public interface RunScheduleRepository extends JpaRepository<RunSchedule, Long> {

    // @EntityGraph: listede her zamanlamanın takım/senaryo adını ve ortamlarını göstereceğiz. Bu olmasaydı Hibernate
    // her satır için ayrıca SELECT atardı ("N+1" sorunu). attributePaths'teki ilişkileri aynı sorguda JOIN ile getirir.
    @EntityGraph(attributePaths = {"suite", "scenario", "environments"})
    List<RunSchedule> findAllByOrderByName();

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);

    /**
     * Zamanı gelmiş ilk zamanlamayı KİLİTLEYEREK alır (transaction bitene kadar).
     *
     * FOR UPDATE: satırı kilitler; başka bir transaction aynı satırı alamaz.
     * SKIP LOCKED: kilitli satırı beklemeden atlar. Uygulama birden fazla sunucuda çalışsa bile
     * aynı zamanlama aynı anda iki kez alınmaz; her sunucu bir sonraki boş satıra geçer.
     */
    @Query(value = """
            SELECT * FROM run_schedule
            WHERE enabled AND next_run_at <= :now
            ORDER BY next_run_at, id
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<RunSchedule> lockNextDue(@Param("now") Instant now);
}
