package com.demir.testhub.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByUsername(String username);

    boolean existsByUsername(String username);

    List<AppUser> findAllByOrderByUsername();

    long countByAdminTrueAndEnabledTrue();

    /**
     * Tabloyu transaction bitene kadar yazmaya kilitler (okuma serbest). "Hiç kullanıcı yoksa oluştur" ve "son yönetici
     * kapatılamaz" kuralları önce sayar sonra yazar; iki istek aynı anda saysa ikisi de geçerdi.
     */
    @Modifying
    @Query(value = "LOCK TABLE app_user IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
    void lockTable();
}
