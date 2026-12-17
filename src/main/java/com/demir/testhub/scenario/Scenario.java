package com.demir.testhub.scenario;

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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Çok adımlı iş senaryosu: test case'lerin sıralı listesi. V6__scenario.sql içindeki "scenario" tablosu.
 *
 * Senaryo bir projeye ait DEĞİL (V14): adımlar farklı projelerin (servislerin) testleri olabilir.
 * Ad tüm sistemde tekildir.
 */
@Entity
@Table(name = "scenario")
public class Scenario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 2000)
    private String description;

    // @ElementCollection: ayrı bir entity yazmadan, bu senaryoya ait değerlerin listesini başka bir tabloda
    // (scenario_step) tutar. Her satır: scenario_id + position + adımın alanları (bkz. ScenarioStep; V19, V20).
    // @OrderColumn: listedeki sırayı "position" sütununa yazar (0, 1, 2...); okurken de o sırayla getirir.
    // Adımda test case nesnesi değil yalnızca id'si duruyor: senaryo paketi test'in içini bilmek zorunda değil,
    // çalıştırırken TestCaseService'ten alıyor.
    @ElementCollection
    @CollectionTable(name = "scenario_step", joinColumns = @JoinColumn(name = "scenario_id"))
    @OrderColumn(name = "position")
    private List<ScenarioStep> steps = new ArrayList<>();

    // Varsayılan başlangıç değişkenleri (V15). @JdbcTypeCode(SqlTypes.JSON): Map'i JSONB sütununa JSON olarak
    // yazar/okur; ayrı bir tablo gerekmez. Sır içermez (ScenarioService adı token/şifre olanları reddeder).
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> defaultVariables = new LinkedHashMap<>();

    // Bağlı veri seti (V18), yoksa null. Bağlıysa senaryo veri setinin her satırı için bir kez çalışır.
    // @ManyToOne yerine yalnızca id: senaryo paketi veri setinin içini bilmek zorunda değil, gerektiğinde
    // DatasetService'ten alıyor (adımlardaki testCaseId ile aynı yaklaşım).
    @Column(name = "dataset_id")
    private Long datasetId;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    public Scenario() {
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

    /** Adımlar, çalışma sırasıyla. Değiştirilemez görünüm; değiştirmek için setSteps. */
    public List<ScenarioStep> getSteps() {
        return Collections.unmodifiableList(steps);
    }

    /**
     * Test çalıştıran adımların (test, sorgula) testleri, sırasıyla (aynı test birden çok kez geçebilir).
     * Bekleme/atama adımları atlanır.
     */
    public List<Long> getTestCaseIds() {
        return steps.stream().filter(s -> s.type().runsTest()).map(ScenarioStep::testCaseId).toList();
    }

    // Listeyi yenisiyle değiştirmek yerine içini güncelliyoruz: Hibernate'in takip ettiği liste nesnesi
    // aynı kalsın, yalnızca değişen adımlar için SQL üretsin.
    public void setSteps(List<ScenarioStep> steps) {
        this.steps.clear();
        this.steps.addAll(steps);
    }

    public Map<String, String> getDefaultVariables() {
        return defaultVariables;
    }

    public void setDefaultVariables(Map<String, String> defaultVariables) {
        // Kopyası: dışarıdan gelen (belki değiştirilemez) Map nesnesi entity'nin içine konmasın.
        this.defaultVariables = new LinkedHashMap<>(defaultVariables);
    }

    public Long getDatasetId() {
        return datasetId;
    }

    public void setDatasetId(Long datasetId) {
        this.datasetId = datasetId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
