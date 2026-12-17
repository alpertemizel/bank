package com.demir.testhub.testcase;

import com.demir.testhub.apispec.ApiEndpoint;
import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.QueryParam;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Kaydedilmiş bir API isteği: "PayHub - ödeme sorgula" gibi. Hangi ortamda çalışacağı çalıştırma anında
 * seçilir; bu yüzden burada ortam yok. V4__test_case.sql içindeki "test_case" tablosu.
 */
@Entity
@Table(name = "test_case")
public class TestCase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    // İsteğe bağlı: testin hangi endpoint'i sınadığı. null olabilir (elle yazılmış istek ya da spec silinmiş).
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "api_endpoint_id")
    private ApiEndpoint apiEndpoint;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false, length = 10)
    private String httpMethod;

    @Column(nullable = false, length = 2000)
    private String path;

    // @JdbcTypeCode(SqlTypes.JSON): Hibernate bu alanı JSON'a çevirip JSONB sütununa yazar, okurken de
    // JSON'dan Map/List'e geri çevirir. Çeviriyi Jackson kütüphanesi yapar (record'ları da tanır).
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> pathParams;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<QueryParam> queryParams;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<HttpHeader> headers;

    @Column(columnDefinition = "text")
    private String body;

    // Beklenen sonuçlar ve yanıttan çekilecek değişkenler (V5). Bunlar da JSONB.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<Assertion> assertions;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<Extraction> extractions;

    // Regresyon kontrolü (V11): açıksa yanıt, bu testin aynı ortamdaki referans yanıtıyla karşılaştırılır.
    @Column(nullable = false)
    private boolean regressionEnabled;

    // Karşılaştırmada yok sayılacak alanlar ("$.id", "$.items[*].createdAt"). Bkz. IgnorePath.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<String> regressionIgnorePaths;

    // Tekrar deneme (V21): geçici hatada istek en fazla bu kadar kez yeniden gönderilir. Yalnızca GET/HEAD/OPTIONS.
    @Column(nullable = false)
    private int retryAttempts;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected TestCase() {
    }

    public TestCase(Project project) {
        this.project = project;
    }

    public Long getId() {
        return id;
    }

    public Project getProject() {
        return project;
    }

    public ApiEndpoint getApiEndpoint() {
        return apiEndpoint;
    }

    public void setApiEndpoint(ApiEndpoint apiEndpoint) {
        this.apiEndpoint = apiEndpoint;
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

    public String getHttpMethod() {
        return httpMethod;
    }

    public void setHttpMethod(String httpMethod) {
        this.httpMethod = httpMethod;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public Map<String, String> getPathParams() {
        return pathParams;
    }

    public void setPathParams(Map<String, String> pathParams) {
        this.pathParams = pathParams;
    }

    public List<QueryParam> getQueryParams() {
        return queryParams;
    }

    public void setQueryParams(List<QueryParam> queryParams) {
        this.queryParams = queryParams;
    }

    public List<HttpHeader> getHeaders() {
        return headers;
    }

    public void setHeaders(List<HttpHeader> headers) {
        this.headers = headers;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public List<Assertion> getAssertions() {
        return assertions;
    }

    public void setAssertions(List<Assertion> assertions) {
        this.assertions = assertions;
    }

    public List<Extraction> getExtractions() {
        return extractions;
    }

    public void setExtractions(List<Extraction> extractions) {
        this.extractions = extractions;
    }

    public boolean isRegressionEnabled() {
        return regressionEnabled;
    }

    public void setRegressionEnabled(boolean regressionEnabled) {
        this.regressionEnabled = regressionEnabled;
    }

    public List<String> getRegressionIgnorePaths() {
        return regressionIgnorePaths;
    }

    public void setRegressionIgnorePaths(List<String> regressionIgnorePaths) {
        this.regressionIgnorePaths = regressionIgnorePaths;
    }

    public int getRetryAttempts() {
        return retryAttempts;
    }

    public void setRetryAttempts(int retryAttempts) {
        this.retryAttempts = retryAttempts;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
