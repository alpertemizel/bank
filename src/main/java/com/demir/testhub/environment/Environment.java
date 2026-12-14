package com.demir.testhub.environment;

import com.demir.testhub.project.Project;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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

    // --- Kimlik bilgisi (V3). Hepsi null ise ortamın kimlik bilgisi yok. ---

    // EnumType.STRING: enum'u adıyla ("BEARER") saklar. Bkz. AuthType.
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private AuthType authType;

    @Column(length = 200)
    private String authUsername;

    @Column(length = 100)
    private String authHeaderName;

    // Şifreli sır ("v1:..."). Düz metin bu entity'de hiç bulunmaz; şifreleme servis katmanında yapılır.
    @Column(columnDefinition = "text")
    private String authSecretEncrypted;

    @Column(length = 20)
    private String authSecretMasked;

    // Yalnızca OAUTH2_CLIENT_CREDENTIALS (V12): token adresi ve istenecek yetkiler (scope).
    @Column(length = 500)
    private String authTokenUrl;

    @Column(length = 500)
    private String authScope;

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

    public AuthType getAuthType() {
        return authType;
    }

    public String getAuthUsername() {
        return authUsername;
    }

    public String getAuthHeaderName() {
        return authHeaderName;
    }

    public String getAuthSecretEncrypted() {
        return authSecretEncrypted;
    }

    public String getAuthSecretMasked() {
        return authSecretMasked;
    }

    public String getAuthTokenUrl() {
        return authTokenUrl;
    }

    public String getAuthScope() {
        return authScope;
    }

    /**
     * Kimlik bilgisi alanları ayrı ayrı setter yerine tek metotla değişir: veritabanındaki
     * "hepsi birlikte var ya da hepsi null" kuralı (environment_auth_complete_check) Java'da da korunur.
     */
    public void setCredential(AuthType authType, String username, String headerName,
                              String secretEncrypted, String secretMasked, String tokenUrl, String scope) {
        this.authType = authType;
        this.authUsername = username;
        this.authHeaderName = headerName;
        this.authSecretEncrypted = secretEncrypted;
        this.authSecretMasked = secretMasked;
        this.authTokenUrl = tokenUrl;
        this.authScope = scope;
    }

    public void clearCredential() {
        setCredential(null, null, null, null, null, null, null);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
