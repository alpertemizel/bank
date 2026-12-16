package com.demir.testhub.dataset;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Veri seti oluşturma ve güncelleme isteği. Tablonun tamamı birlikte gönderilir.
 *
 * {"name": "Transfer verileri", "description": "...",
 *  "columns": ["amount", "currency", "expectedCode"],
 *  "rows": [{"amount": "1000", "currency": "KGS", "expectedCode": "SUCCESS"}, ...]}
 *
 * Sütun ve satır kuralları (ad biçimi, en fazla 50 sütun / 1000 satır...) DatasetRules'ta; mesajları
 * sınırları da söylesin diye orada denetleniyor.
 *
 * @param rows değerler hep metin. Satırda olmayan sütun boş metin sayılır. Gönderilmezse boş tablo.
 * @param columnTypes sütun → tür (TEXT, NUMBER, BOOLEAN); yazılmayan sütun TEXT. NUMBER sütunun değeri JSON
 *                    gövdede "{{data.x}}" ile sayı olarak gider. Gönderilmezse hepsi TEXT.
 */
public record DatasetRequest(

        @NotBlank(message = "Veri seti adı boş olamaz")
        @Size(max = 200, message = "Veri seti adı en fazla 200 karakter olabilir")
        String name,

        @Size(max = 2000, message = "Açıklama en fazla 2000 karakter olabilir")
        String description,

        List<String> columns,

        List<Map<String, String>> rows,

        Map<String, ColumnType> columnTypes
) {

    public DatasetRequest {
        columns = columns == null ? List.of() : columns;
        rows = rows == null ? List.of() : rows;
        columnTypes = columnTypes == null ? Map.of() : columnTypes;
    }
}
