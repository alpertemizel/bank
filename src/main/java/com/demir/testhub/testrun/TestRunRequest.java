package com.demir.testhub.testrun;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Test çalıştırma isteği: POST /api/projects/{projectId}/test-cases/{id}/run
 *
 * {"environmentId": 3, "variables": {"customerId": "CUST-001"}}
 *
 * @param variables testteki {{degisken}} yerlerine konacak değerler. Sentetik test verisi olmalı.
 */
public record TestRunRequest(

        @NotNull(message = "Ortam seçilmeli")
        Long environmentId,

        @Size(max = 100, message = "En fazla 100 değişken verilebilir")
        Map<String, String> variables
) {

    public TestRunRequest {
        variables = variables == null ? Map.of() : variables;
    }

    // Değişkenlerde token olabilir; otomatik toString() loglara sızdırmasın.
    @Override
    public String toString() {
        return "TestRunRequest[environmentId=" + environmentId + ", variables=" + variables.keySet() + "]";
    }
}
