package com.demir.testhub.scenario;

import com.demir.testhub.testrun.TestRunRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * Senaryolar projenin alt kaynağı: /api/projects/{projectId}/scenarios
 * Çalıştırma: POST .../scenarios/{id}/run
 */
@RestController
@RequestMapping("/api/projects/{projectId}/scenarios")
public class ScenarioController {

    private final ScenarioService scenarioService;
    private final ScenarioRunService scenarioRunService;

    public ScenarioController(ScenarioService scenarioService, ScenarioRunService scenarioRunService) {
        this.scenarioService = scenarioService;
        this.scenarioRunService = scenarioRunService;
    }

    @GetMapping
    public List<ScenarioResponse> list(@PathVariable Long projectId) {
        return scenarioService.findAll(projectId);
    }

    @GetMapping("/{id}")
    public ScenarioResponse get(@PathVariable Long projectId, @PathVariable Long id) {
        return scenarioService.findById(projectId, id);
    }

    @PostMapping
    public ResponseEntity<ScenarioResponse> create(@PathVariable Long projectId,
                                                   @Valid @RequestBody ScenarioRequest request) {
        ScenarioResponse created = scenarioService.create(projectId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public ScenarioResponse update(@PathVariable Long projectId, @PathVariable Long id,
                                   @Valid @RequestBody ScenarioRequest request) {
        return scenarioService.update(projectId, id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long id) {
        scenarioService.delete(projectId, id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Senaryoyu seçilen ortamda çalıştırır. Test çalıştırmadaki gibi: senaryo kalsa da 200 döner,
     * sonuç gövdedeki "passed" alanındadır. İstek gövdesi tek testle aynı: {"environmentId": 3, "variables": {...}}
     */
    @PostMapping("/{id}/run")
    public ScenarioRunResponse run(@PathVariable Long projectId, @PathVariable Long id,
                                   @Valid @RequestBody TestRunRequest request) {
        return scenarioRunService.run(projectId, id, request);
    }
}
