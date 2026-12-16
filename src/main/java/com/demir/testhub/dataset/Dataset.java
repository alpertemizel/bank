package com.demir.testhub.dataset;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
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
 * Veri seti: veriye dayalı test için satır satır girdiler. V18__dataset.sql içindeki "dataset" tablosu.
 *
 * Senaryoya bağlanınca senaryo HER SATIR için bir kez çalışır (iterasyon); satırdaki değerler adımlarda
 * {{data.sutunAdi}} olarak kullanılır. Projeye ait değildir (senaryolar gibi, bkz. V14).
 *
 * Sütunlar ve satırlar JSONB sütunlarında durur (neden ayrı tablo değil: V18'deki açıklama).
 */
@Entity
@Table(name = "dataset")
public class Dataset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 2000)
    private String description;

    // Sütun adları, sırasıyla. @JdbcTypeCode(SqlTypes.JSON): listeyi JSONB'ye JSON dizisi olarak yazar/okur.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "column_names", nullable = false)
    private List<String> columns = new ArrayList<>();

    // Satırlar: her satır "sütun adı → değer". JSONB anahtar sırasını korumaz; sırayı "columns" belirler.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "data_rows", nullable = false)
    private List<Map<String, String>> rows = new ArrayList<>();

    // Sütun türleri (V19): {"amount": "NUMBER"}. Her sütun yazılır (TEXT olanlar da); bkz. ColumnType.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "column_types", nullable = false)
    private Map<String, ColumnType> columnTypes = new LinkedHashMap<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    public Dataset() {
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

    public List<String> getColumns() {
        return columns;
    }

    public List<Map<String, String>> getRows() {
        return rows;
    }

    public Map<String, ColumnType> getColumnTypes() {
        return columnTypes;
    }

    /**
     * İçeriği (sütunlar + türleri + satırlar) birlikte değiştirir: üçü hep birbirine uygun olmalı.
     * Yeni liste nesneleri atıyoruz; Hibernate JSON sütunlarındaki değişikliği eski ve yeni değeri
     * karşılaştırarak fark eder.
     */
    public void setContent(DatasetContent content) {
        this.columns = new ArrayList<>(content.columns());
        this.columnTypes = new LinkedHashMap<>(content.columnTypes());
        this.rows = new ArrayList<>(content.rows());
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
