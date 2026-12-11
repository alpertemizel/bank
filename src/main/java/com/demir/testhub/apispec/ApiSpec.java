package com.demir.testhub.apispec;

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
 * Bir projeye yüklenmiş OpenAPI/Swagger dosyası. V2__api_spec.sql içindeki "api_spec" tablosu.
 *
 * Endpoint'ler ayrı bir entity'de (ApiEndpoint) durur ve oradan buraya @ManyToOne ile bağlanır.
 * Burada ters yönde bir "List<ApiEndpoint> endpoints" alanı bilerek yok: spec'i her okuduğumuzda
 * yüzlerce endpoint'i de taşımak istemiyoruz; gerektiğinde ApiEndpointRepository ile ayrıca çekiyoruz.
 *
 * Bilerek setter yok: bir spec yüklendikten sonra değişmez. Yeni sürüm gelirse (ileride)
 * yeniden import edilir.
 */
@Entity
@Table(name = "api_spec")
public class ApiSpec {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 50)
    private String version;

    @Column(length = 255)
    private String fileName;

    // columnDefinition = "text": tablodaki sütun VARCHAR(n) değil, uzunluk sınırı olmayan TEXT.
    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected ApiSpec() {
    }

    public ApiSpec(Project project, String title, String version, String fileName, String content) {
        this.project = project;
        this.title = title;
        this.version = version;
        this.fileName = fileName;
        this.content = content;
    }

    public Long getId() {
        return id;
    }

    public Project getProject() {
        return project;
    }

    public String getTitle() {
        return title;
    }

    public String getVersion() {
        return version;
    }

    public String getFileName() {
        return fileName;
    }

    public String getContent() {
        return content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
