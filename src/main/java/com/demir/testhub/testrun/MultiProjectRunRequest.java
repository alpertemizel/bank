package com.demir.testhub.testrun;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Senaryo ya da takım çalıştırma isteği. Adımlar farklı projelerden olabildiği için tek bir ortam yerine
 * her proje için bir ortam seçilir:
 *
 * {"environments": {"3": 7, "5": 12}, "variables": {"customerId": "CUST-001"}}
 *
 * JSON'da nesne anahtarları her zaman metindir ("3"); Jackson bunları Map<Long, Long>'a çevirirken sayıya dönüştürür.
 *
 * @param environments proje kimliği → o projenin ortam kimliği. Senaryoda geçen her proje için bir ortam olmalı;
 *                     senaryoda olmayan projeler yok sayılır.
 * @param variables    adımlardaki {{degisken}} yerlerine konacak değerler. Sentetik test verisi olmalı.
 */
public record MultiProjectRunRequest(

        @NotNull(message = "Ortam seçilmeli")
        @Size(max = 50, message = "En fazla 50 API için ortam seçilebilir")
        Map<Long, Long> environments,

        @Size(max = 100, message = "En fazla 100 değişken verilebilir")
        Map<String, String> variables
) {

    public MultiProjectRunRequest {
        variables = variables == null ? Map.of() : variables;
    }

    // Değişkenlerde token olabilir; otomatik toString() loglara sızdırmasın.
    @Override
    public String toString() {
        return "MultiProjectRunRequest[environments=" + environments + ", variables=" + variables.keySet() + "]";
    }
}
