package com.demir.testhub.regression;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.testcase.TestCase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Bir testin bir ortamdaki referans yanıtı. V11__regression.sql içindeki "regression_baseline" tablosu.
 *
 * Test ve ortam bir kez belirlenir (setter yok). Yanıt alanları ise "bu çalıştırmayı yeni referans yap"
 * denince değişir (replace).
 */
@Entity
@Table(name = "regression_baseline")
public class RegressionBaseline {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "test_case_id", nullable = false, updatable = false)
    private TestCase testCase;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "environment_id", nullable = false, updatable = false)
    private Environment environment;

    @Column(nullable = false)
    private int status;

    @Column(length = 200)
    private String contentType;

    @Column(columnDefinition = "text")
    private String body;

    private Long sourceRunId;

    @Column(nullable = false)
    private Instant capturedAt;

    protected RegressionBaseline() {
    }

    public RegressionBaseline(TestCase testCase, Environment environment) {
        this.testCase = testCase;
        this.environment = environment;
    }

    /** Referansı yeni bir yanıtla değiştirir. */
    public void replace(int status, String contentType, String body, Long sourceRunId, Instant capturedAt) {
        this.status = status;
        this.contentType = contentType;
        this.body = body;
        this.sourceRunId = sourceRunId;
        this.capturedAt = capturedAt;
    }

    public Long getId() {
        return id;
    }

    public TestCase getTestCase() {
        return testCase;
    }

    public Environment getEnvironment() {
        return environment;
    }

    public int getStatus() {
        return status;
    }

    public String getContentType() {
        return contentType;
    }

    public String getBody() {
        return body;
    }

    public Long getSourceRunId() {
        return sourceRunId;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }
}
