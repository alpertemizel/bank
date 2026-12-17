package com.demir.testhub.scenario;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;

/**
 * Senaryonun bir adımı (scenario_step tablosunun bir satırı).
 *
 * Anahtar (V19), adımın sonraki adımlardaki adı: "login" anahtarlı adımın yanıttan çektiği accessToken,
 * sonraki adımlarda {{steps.login.accessToken}} olarak kullanılır. Senaryo içinde tekildir.
 *
 * Tür (V20) hangi alanların dolu olduğunu belirler; StepRules bunu kaydederken denetler, veritabanı da CHECK ile:
 *   REQUEST       testCaseId
 *   DELAY         delayMs
 *   SET_VARIABLE  assignments
 *
 * @Embeddable record: kimliği olmayan, Scenario'nun parçası olarak saklanan değişmez değer (bkz. Scenario.steps).
 *
 * @param name      ekranda görünen ad; null ise testin adı / türün adı gösterilir
 * @param condition formül; true değilse adım atlanır. null: her zaman çalışır.
 */
@Embeddable
public record ScenarioStep(

        @Column(name = "test_case_id")
        Long testCaseId,

        @Column(name = "step_key", nullable = false, length = 64)
        String stepKey,

        // EnumType.STRING: veritabanına sıra numarası (0, 1, 2) değil adı ("REQUEST") yazılır. Enum'a yeni değer
        // eklenince ya da sırası değişince eski kayıtların anlamı kaymaz.
        @Enumerated(EnumType.STRING)
        @Column(name = "step_type", nullable = false, length = 20)
        StepType type,

        @Column(name = "step_name", length = 200)
        String name,

        @Column(name = "run_condition", length = 1000)
        String condition,

        @Column(name = "delay_ms")
        Integer delayMs,

        @JdbcTypeCode(SqlTypes.JSON)
        @Column(name = "assignments")
        List<Assignment> assignments
) {

    /** Test adımı (V20 öncesi tek tür); koşulsuz, adsız. */
    public static ScenarioStep request(Long testCaseId, String stepKey) {
        return new ScenarioStep(testCaseId, stepKey, StepType.REQUEST, null, null, null, null);
    }
}
