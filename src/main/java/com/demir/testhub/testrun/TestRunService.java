package com.demir.testhub.testrun;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.TestCaseService;
import com.demir.testhub.testcase.Variables;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Tek bir testi çalıştırma: testi ve ortamı bulur (ikisi de bu projenin olmalı, değilse 404),
 * girilen değişkenleri denetler, motoru (TestRunner) çağırır.
 *
 * @Transactional değil (bkz. RequestExecutor): test ve ortam kendi kısa transaction'larında okunur.
 */
@Service
public class TestRunService {

    private final TestCaseService testCaseService;
    private final EnvironmentService environmentService;
    private final TestRunner testRunner;

    public TestRunService(TestCaseService testCaseService, EnvironmentService environmentService,
                          TestRunner testRunner) {
        this.testCaseService = testCaseService;
        this.environmentService = environmentService;
        this.testRunner = testRunner;
    }

    public TestRunResponse run(Long projectId, Long testCaseId, TestRunRequest request) {
        TestCaseResponse testCase = testCaseService.findById(projectId, testCaseId);
        Environment environment = environmentService.getEnvironment(projectId, request.environmentId());
        checkVariables(request.variables());
        return testRunner.run(testCase, environment, request.variables()).response();
    }

    private static void checkVariables(Map<String, String> variables) {
        variables.forEach((name, value) -> {
            if (name == null || !Variables.NAME.matcher(name).matches()) {
                throw new BadRequestException("Geçersiz değişken adı: '" + name + "'");
            }
            if (value == null) {
                throw new BadRequestException("Değişkenin değeri boş olamaz: " + name);
            }
            if (value.length() > 10_000) {
                throw new BadRequestException("Değişken değeri en fazla 10.000 karakter olabilir: " + name);
            }
        });
    }
}
