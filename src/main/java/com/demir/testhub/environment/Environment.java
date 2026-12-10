package com.demir.testhub.environment;

import com.demir.testhub.project.Project;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * Bir projenin çalıştığı ortam (DEV, TEST, UAT) ve o ortamın adresi (baseUrl).
 * Ör. PayHub projesinin DEV ortamı → https://payhub-dev.demir.local
 * Testler "hangi ortamda koşsun?" sorusunun cevabını buradan alır.
 *
 * V1__init.sql içindeki "environment" tablosunun Java karşılığı.
 *
 * Not: Spring'in de org.springframework.core.env.Environment adında bir sınıfı var.
 * Bu paketteki "Environment" bizim entity'mizdir; import ederken paketine dikkat et.
 */
@Entity
@Table(name = "environment")
public class Environment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // @ManyToOne: "birçok ortam → tek bir proje". Tablodaki project_id yabancı anahtarına karşılık gelir.
    // LAZY: ortamı okurken proje satırını hemen çekme; ancak getProject() ile gerçekten gerekirse çek.
    // updatable = false: bir ortam oluşturulduktan sonra başka projeye taşınamaz (setter da yok).
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false, length = 500)
    private String baseUrl;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected Environment() {
    }

    public Environment(Project project, String name, String baseUrl) {
        this.project = project;
        this.name = name;
        this.baseUrl = baseUrl;
    }

    public Long getId() {
        return id;
    }

    public Project getProject() {
        return project;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
