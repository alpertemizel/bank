package com.demir.testhub.token;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ApiTokenRepository extends JpaRepository<ApiToken, Long> {

    Optional<ApiToken> findByTokenHash(String tokenHash);

    List<ApiToken> findAllByUserIdOrderByName(Long userId);

    Optional<ApiToken> findByIdAndUserId(Long id, Long userId);

    boolean existsByUserIdAndName(Long userId, String name);

    @Modifying
    @Query("delete from ApiToken t where t.userId = :userId")
    int deleteAllOf(@Param("userId") Long userId);

    /** Son kullanım anı en fazla dakikada bir yazılır: CI her 2 saniyede sorar, her istekte yazmak boşuna yük olurdu. */
    @Modifying
    @Query("update ApiToken t set t.lastUsedAt = :now where t.id = :id and (t.lastUsedAt is null or t.lastUsedAt < :before)")
    void touch(@Param("id") Long id, @Param("now") Instant now, @Param("before") Instant before);
}
