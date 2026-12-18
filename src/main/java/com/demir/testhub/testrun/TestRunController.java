package com.demir.testhub.testrun;

import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import com.demir.testhub.history.RunOrigin;
import com.demir.testhub.history.RunTrigger;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test çalıştırma: POST /api/projects/{projectId}/test-cases/{testCaseId}/run
 *
 * Yanıt kodları:
 * - 200: test çalıştı. Geçip geçmediği gövdedeki "passed" alanında (kalan test de 200'dür).
 * - 202: ?async=true ile arka planda başladı; gövdede runId, sonucu GET /api/runs/{runId} (Faz 6a).
 * - 400: istek hatalı (ortam seçilmemiş, geçersiz değişken adı).
 * - 404: proje, test ya da ortam yok.
 * - 429: aynı anda çalıştırma sınırı dolu.
 */
@RestController
@RequiresPermission(Permission.RUN)
public class TestRunController {

    private final TestRunService testRunService;

    public TestRunController(TestRunService testRunService) {
        this.testRunService = testRunService;
    }

    // ResponseEntity<?>: yanıtın türü async'e göre değişir (sonuç ya da yalnızca numara). "?" herhangi bir tür demek.
    @PostMapping("/api/projects/{projectId}/test-cases/{testCaseId}/run")
    public ResponseEntity<?> run(@PathVariable Long projectId, @PathVariable Long testCaseId,
                                 @RequestParam(defaultValue = "false") boolean async,
                                 @RequestParam(defaultValue = "MANUAL") RunTrigger trigger,
                                 @Valid @RequestBody TestRunRequest request) {
        RunOrigin origin = RunOrigin.requested(trigger);
        if (async) {
            return testRunService.start(projectId, testCaseId, request, origin).accepted();
        }
        return ResponseEntity.ok(testRunService.run(projectId, testCaseId, request, origin));
    }
}
