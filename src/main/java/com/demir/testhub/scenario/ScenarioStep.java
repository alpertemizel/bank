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
 *   POLL          testCaseId, untilCondition, pollIntervalMs, pollTimeoutMs (V22)
 *
 * Bölüm (V23): ana adım (MAIN) ya da temizlik adımı (CLEANUP). Temizlik adımları senaryonun en sonunda durur ve ana
 * adımlar nasıl biterse bitsin çalışır (bkz. StepPhase).
 *
 * @Embeddable record: kimliği olmayan, Scenario'nun parçası olarak saklanan değişmez değer (bkz. Scenario.steps).
 *
 * @param name      ekranda görünen ad; null ise testin adı / türün adı gösterilir
 * @param condition      formül; true değilse adım atlanır. null: her zaman çalışır.
 * @param untilCondition sorgula adımında: true olunca sorgulama biter
 * @param pollIntervalMs sorgula adımında: iki sorgu arasındaki bekleme
 * @param pollTimeoutMs  sorgula adımında: en uzun toplam süre
 * @param inputs         test adımında (V26): testin değişkenlerine bu adıma özel değerler (bkz. StepInput); yoksa null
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

        @Enumerated(EnumType.STRING)
        @Column(name = "phase", nullable = false, length = 10)
        StepPhase phase,

        @Column(name = "step_name", length = 200)
        String name,

        @Column(name = "run_condition", length = 1000)
        String condition,

        @Column(name = "delay_ms")
        Integer delayMs,

        @JdbcTypeCode(SqlTypes.JSON)
        @Column(name = "assignments")
        List<Assignment> assignments,

        @Column(name = "until_condition", length = 1000)
        String untilCondition,

        @Column(name = "poll_interval_ms")
        Integer pollIntervalMs,

        @Column(name = "poll_timeout_ms")
        Integer pollTimeoutMs,

        @JdbcTypeCode(SqlTypes.JSON)
        @Column(name = "inputs")
        List<StepInput> inputs
) {

    /** Girdi eşlemeleri; yoksa boş liste (null kontrolü her yerde tekrarlanmasın). */
    public List<StepInput> inputList() {
        return inputs == null ? List.of() : inputs;
    }

    /** Test adımı (V20 öncesi tek tür); ana adım, koşulsuz, adsız. */
    public static ScenarioStep request(Long testCaseId, String stepKey) {
        return new ScenarioStep(testCaseId, stepKey, StepType.REQUEST, StepPhase.MAIN, null, null, null, null, null,
                null, null, null);
    }
}
