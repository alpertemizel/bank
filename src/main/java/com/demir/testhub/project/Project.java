package com.demir.testhub.project;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * Test edilen bir servis (ör. PayHub, Titan). Ortamlar, API tanımları ve testler bir projeye bağlıdır.
 * V1__init.sql içindeki "project" tablosunun Java karşılığı.
 */
@Entity
@Table(name = "project")
public class Project {

    // BIGSERIAL: ID'yi veritabanı üretir, biz vermeyiz.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String name;

    @Column(length = 1000)
    private String description;

    // Kayıt ilk oluşturulduğunda Hibernate doldurur; sonra hiç değişmez.
    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    // Her güncellemede Hibernate yeniler.
    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    // JPA, veritabanından okurken nesneyi bu boş constructor ile yaratır.
    protected Project() {
    }

    public Project(String name, String description) {
        this.name = name;
        this.description = description;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
