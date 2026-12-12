package com.demir.testhub.testrun;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test çalıştırma: POST /api/projects/{projectId}/test-cases/{testCaseId}/run
 *
 * Yanıt kodları:
 * - 200: test çalıştı. Geçip geçmediği gövdedeki "passed" alanında (kalan test de 200'dür).
 * - 400: istek hatalı (ortam seçilmemiş, geçersiz değişken adı).
 * - 404: proje, test ya da ortam yok.
 */
@RestController
public class TestRunController {

    private final TestRunService testRunService;

    public TestRunController(TestRunService testRunService) {
        this.testRunService = testRunService;
    }

    @PostMapping("/api/projects/{projectId}/test-cases/{testCaseId}/run")
    public TestRunResponse run(@PathVariable Long projectId, @PathVariable Long testCaseId,
                               @Valid @RequestBody TestRunRequest request) {
        return testRunService.run(projectId, testCaseId, request);
    }
}
