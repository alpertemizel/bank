package com.demir.testhub.suite;

import com.demir.testhub.testcase.TestCaseResponse;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Takımın, çalıştırmanın anlık görüntüsüne (testrun.RunSnapshot.definition) yazılan hali.
 *
 * @param updatedAt   takımın bu çalıştırmadaki son değiştirilme zamanı
 * @param testCaseIds testler, çalışma sırasıyla; tam halleri RunSnapshot.testCases'te
 */
public record SuiteDefinition(
        Long id,
        String name,
        String description,
        Instant updatedAt,
        Map<String, String> defaultVariables,
        List<Long> testCaseIds
) {

    static SuiteDefinition of(TestSuiteService.Loaded loaded) {
        TestSuiteResponse suite = loaded.suite();
        return new SuiteDefinition(suite.id(), suite.name(), suite.description(), suite.updatedAt(),
                suite.defaultVariables(), loaded.testCases().stream().map(TestCaseResponse::id).toList());
    }
}
