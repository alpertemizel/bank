package com.demir.testhub.apispec;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Spec içindeki tek bir işlem: HTTP method + path, ör. "POST /payments".
 * V2__api_spec.sql içindeki "api_endpoint" tablosu.
 *
 * İleride test case'ler hangi endpoint'i test ettiklerini bu kayda bağlanarak söyleyecek.
 */
@Entity
@Table(name = "api_endpoint")
public class ApiEndpoint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "api_spec_id", nullable = false, updatable = false)
    private ApiSpec apiSpec;

    @Column(nullable = false, length = 10)
    private String httpMethod;

    @Column(nullable = false, length = 500)
    private String path;

    @Column(length = 200)
    private String operationId;

    @Column(length = 500)
    private String summary;

    @Column(length = 100)
    private String tag;

    @Column(nullable = false)
    private boolean deprecated;

    protected ApiEndpoint() {
    }

    public ApiEndpoint(ApiSpec apiSpec, String httpMethod, String path, String operationId,
                       String summary, String tag, boolean deprecated) {
        this.apiSpec = apiSpec;
        this.httpMethod = httpMethod;
        this.path = path;
        this.operationId = operationId;
        this.summary = summary;
        this.tag = tag;
        this.deprecated = deprecated;
    }

    public Long getId() {
        return id;
    }

    public ApiSpec getApiSpec() {
        return apiSpec;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public String getPath() {
        return path;
    }

    public String getOperationId() {
        return operationId;
    }

    public String getSummary() {
        return summary;
    }

    public String getTag() {
        return tag;
    }

    public boolean isDeprecated() {
        return deprecated;
    }
}
