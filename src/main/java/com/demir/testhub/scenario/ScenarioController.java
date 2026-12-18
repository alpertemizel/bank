package com.demir.testhub.scenario;

import com.demir.testhub.access.AccessTarget;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import com.demir.testhub.access.SignedIn;
import com.demir.testhub.history.RunOrigin;
import com.demir.testhub.history.RunTrigger;
import com.demir.testhub.testrun.MultiProjectRunRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * Senaryolar projelerden bağımsız (V14): /api/scenarios
 * Çalıştırma: POST /api/scenarios/{id}/run
 */
@RestController
@RequiresPermission(value = Permission.EDIT, on = AccessTarget.SCENARIO)
@RequestMapping("/api/scenarios")
public class ScenarioController {

    private final ScenarioService scenarioService;
    private final ScenarioRunService scenarioRunService;

    public ScenarioController(ScenarioService scenarioService, ScenarioRunService scenarioRunService) {
        this.scenarioService = scenarioService;
        this.scenarioRunService = scenarioRunService;
    }

    @SignedIn
    @GetMapping
    public List<ScenarioResponse> list() {
        return scenarioService.findAll();
    }

    @RequiresPermission(value = Permission.VIEW, on = AccessTarget.SCENARIO)
    @GetMapping("/{id}")
    public ScenarioResponse get(@PathVariable Long id) {
        return scenarioService.findById(id);
    }

    @RequiresPermission(value = Permission.EDIT, on = AccessTarget.ANY_PROJECT)
    @PostMapping
    public ResponseEntity<ScenarioResponse> create(@Valid @RequestBody ScenarioRequest request) {
        ScenarioResponse created = scenarioService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public ScenarioResponse update(@PathVariable Long id, @Valid @RequestBody ScenarioRequest request) {
        return scenarioService.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        scenarioService.delete(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Senaryoyu çalıştırır; her proje için seçilen ortamı kullanır. Senaryo kalsa da 200 döner,
     * sonuç gövdedeki "passed" alanındadır.
     * İstek: {"environments": {"3": 7, "5": 12}, "variables": {...}}
     */
    @RequiresPermission(value = Permission.RUN, on = AccessTarget.SCENARIO)
    @PostMapping("/{id}/run")
    public ResponseEntity<?> run(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean async,
                                 @RequestParam(defaultValue = "MANUAL") RunTrigger trigger,
                                 @Valid @RequestBody MultiProjectRunRequest request) {
        // ?async=true (Faz 6a): beklemeden 202 + {"runId": 42, "status": "RUNNING"}; sonuç GET /api/runs/42.
        // Doğrulama hataları (404/400) ve sınır (429) yine hemen döner.
        // ?trigger=CI (Faz 6b): çalıştırmayı bir CI işi başlattı; geçmişte "CI" diye görünür.
        RunOrigin origin = RunOrigin.requested(trigger);
        if (async) {
            return scenarioRunService.start(id, request, origin).accepted();
        }
        return ResponseEntity.ok(scenarioRunService.run(id, request, origin));
    }
}
