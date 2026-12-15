package com.demir.testhub.suite;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Test takımı: birbirinden bağımsız testlerin listesi. V7__test_suite.sql içindeki "test_suite" tablosu.
 * Yapı olarak Scenario ile aynı (@ElementCollection + @OrderColumn); fark çalıştırma kuralında (SuiteRunService).
 * Senaryo gibi bir projeye ait değil (V14): farklı projelerin testlerini içerebilir.
 */
@Entity
@Table(name = "test_suite")
public class TestSuite {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 2000)
    private String description;

    // Her satır: suite_id + position + test_case_id (bkz. Scenario.testCaseIds).
    @ElementCollection
    @CollectionTable(name = "test_suite_item", joinColumns = @JoinColumn(name = "suite_id"))
    @OrderColumn(name = "position")
    @Column(name = "test_case_id", nullable = false)
    private List<Long> testCaseIds = new ArrayList<>();

    // Varsayılan başlangıç değişkenleri (V16); JSONB sütunu (bkz. Scenario.defaultVariables). Sır içermez.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> defaultVariables = new LinkedHashMap<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    public TestSuite() {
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

    public List<Long> getTestCaseIds() {
        return testCaseIds;
    }

    // Scenario'daki gibi: Hibernate'in takip ettiği liste nesnesi aynı kalsın, yalnızca içi değişsin.
    public void setTestCaseIds(List<Long> testCaseIds) {
        this.testCaseIds.clear();
        this.testCaseIds.addAll(testCaseIds);
    }

    public Map<String, String> getDefaultVariables() {
        return defaultVariables;
    }

    public void setDefaultVariables(Map<String, String> defaultVariables) {
        // Kopyası: dışarıdan gelen (belki değiştirilemez) Map nesnesi entity'nin içine konmasın.
        this.defaultVariables = new LinkedHashMap<>(defaultVariables);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
