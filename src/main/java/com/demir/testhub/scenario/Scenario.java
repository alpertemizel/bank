package com.demir.testhub.scenario;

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
 * Çok adımlı iş senaryosu: test case'lerin sıralı listesi. V6__scenario.sql içindeki "scenario" tablosu.
 */
@Entity
@Table(name = "scenario")
public class Scenario {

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

    // @ElementCollection: ayrı bir entity yazmadan, bu senaryoya ait basit değerlerin listesini
    // başka bir tabloda (scenario_step) tutar. Her satır: scenario_id + position + test_case_id.
    // @OrderColumn: listedeki sırayı "position" sütununa yazar (0, 1, 2...); okurken de o sırayla getirir.
    // Adımda test case nesnesi değil yalnızca id'si duruyor: senaryo paketi test'in içini bilmek zorunda değil,
    // çalıştırırken TestCaseService'ten alıyor.
    @ElementCollection
    @CollectionTable(name = "scenario_step", joinColumns = @JoinColumn(name = "scenario_id"))
    @OrderColumn(name = "position")
    @Column(name = "test_case_id", nullable = false)
    private List<Long> testCaseIds = new ArrayList<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected Scenario() {
    }

    public Scenario(Project project) {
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

    // Listeyi yenisiyle değiştirmek yerine içini güncelliyoruz: Hibernate'in takip ettiği liste nesnesi
    // aynı kalsın, yalnızca değişen adımlar için SQL üretsin.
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
