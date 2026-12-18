package com.demir.testhub.regression;

import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Bir testin regresyon referansları: /api/projects/{projectId}/test-cases/{testCaseId}/baselines
 *
 *   GET    .../baselines                    → ortam başına referans yanıtlar
 *   POST   .../baselines  {"runId": 42}     → 42 numaralı çalıştırmanın yanıtını (o ortamın) referansı yap
 *   DELETE .../baselines/{environmentId}    → referansı sil; sonraki başarılı çalıştırma yeni referans olur
 *
 * Referans oluşturmak için ayrı bir uç noktaya gerek yok: regresyon kontrolü açık test ilk geçtiğinde
 * yanıtı kendiliğinden referans olur.
 */
@RestController
@RequiresPermission(Permission.EDIT)
@RequestMapping("/api/projects/{projectId}/test-cases/{testCaseId}/baselines")
public class BaselineController {

    /** POST gövdesi. */
    public record AcceptRunRequest(Long runId) {
    }

    private final RegressionService regressionService;

    public BaselineController(RegressionService regressionService) {
        this.regressionService = regressionService;
    }

    @RequiresPermission(Permission.VIEW)
    @GetMapping
    public List<BaselineResponse> list(@PathVariable Long projectId, @PathVariable Long testCaseId) {
        return regressionService.list(projectId, testCaseId);
    }

    @PostMapping
    public BaselineResponse accept(@PathVariable Long projectId, @PathVariable Long testCaseId,
                                   @RequestBody AcceptRunRequest request) {
        return regressionService.acceptRun(projectId, testCaseId, request.runId());
    }

    @DeleteMapping("/{environmentId}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long testCaseId,
                                       @PathVariable Long environmentId) {
        regressionService.delete(projectId, testCaseId, environmentId);
        return ResponseEntity.noContent().build();
    }
}
