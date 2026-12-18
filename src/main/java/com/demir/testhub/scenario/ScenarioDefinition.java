package com.demir.testhub.scenario;

import com.demir.testhub.scenario.ScenarioService.RunStep;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Senaryonun, çalıştırmanın anlık görüntüsüne (testrun.RunSnapshot.definition) yazılan hali.
 *
 * Adımlar, motorun çalıştırdığı ScenarioStep kayıtlarının kendisi (tür, bölüm, koşul, bekleme, atamalar,
 * sorgulama ayarları...). Adımın testi burada yalnızca id'siyle geçer; testin tam hali RunSnapshot.testCases'te.
 *
 * @param updatedAt senaryonun bu çalıştırmadaki son değiştirilme zamanı (hangi sürümle çalıştığını gösterir)
 * @param datasetId bağlı veri seti; yoksa null (satırları RunSnapshot.dataset'te)
 */
public record ScenarioDefinition(
        Long id,
        String name,
        String description,
        Instant updatedAt,
        Long datasetId,
        Map<String, String> defaultVariables,
        List<ScenarioStep> steps
) {

    static ScenarioDefinition of(ScenarioService.Loaded loaded) {
        ScenarioResponse scenario = loaded.scenario();
        return new ScenarioDefinition(scenario.id(), scenario.name(), scenario.description(), scenario.updatedAt(),
                loaded.dataset() == null ? null : loaded.dataset().id(), scenario.defaultVariables(),
                loaded.steps().stream().map(RunStep::step).toList());
    }
}
