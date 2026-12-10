package com.demir.testhub.project;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Project tablosuna erişim. JpaRepository; save, findById, findAll, deleteById gibi
 * metotları hazır verir. Gövdesini yazmadığımız metotların SQL'ini Spring, metot adından üretir.
 */
public interface ProjectRepository extends JpaRepository<Project, Long> {

    // SELECT EXISTS(... WHERE name = ?) — "bu isimde proje var mı?" kontrolü için.
    boolean existsByName(String name);
}
