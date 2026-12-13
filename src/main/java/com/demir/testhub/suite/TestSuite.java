package com.demir.testhub.suite;

import com.demir.testhub.project.Project;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Test takımı: birbirinden bağımsız testlerin listesi. V7__test_suite.sql içindeki "test_suite" tablosu.
 * Yapı olarak Scenario ile aynı (@ElementCollection + @OrderColumn); fark çalıştırma kuralında (SuiteRunService).
 */
@Entity
@Table(name = "test_suite")
public class TestSuite {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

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

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected TestSuite() {
    }

    public TestSuite(Project project) {
        this.project = project;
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

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
