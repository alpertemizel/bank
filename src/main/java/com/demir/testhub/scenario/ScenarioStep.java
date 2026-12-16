package com.demir.testhub.scenario;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Senaryonun bir adımı (scenario_step tablosunun bir satırı): hangi test ve adımın ANAHTARI (V19).
 *
 * Anahtar, adımın sonraki adımlardaki adı: "login" anahtarlı adımın yanıttan çektiği accessToken,
 * sonraki adımlarda {{steps.login.accessToken}} olarak kullanılır. Senaryo içinde tekildir.
 *
 * @Embeddable record: kimliği olmayan, Scenario'nun parçası olarak saklanan değişmez değer (bkz. Scenario.steps).
 */
@Embeddable
public record ScenarioStep(

        @Column(name = "test_case_id", nullable = false)
        Long testCaseId,

        @Column(name = "step_key", nullable = false, length = 64)
        String stepKey
) {
}
