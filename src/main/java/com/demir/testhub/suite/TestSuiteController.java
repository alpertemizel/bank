package com.demir.testhub.suite;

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
 * Takımlar projelerden bağımsız (V14): /api/test-suites
 * Çalıştırma: POST /api/test-suites/{id}/run
 */
@RestController
@RequiresPermission(value = Permission.EDIT, on = AccessTarget.SUITE)
@RequestMapping("/api/test-suites")
public class TestSuiteController {

    private final TestSuiteService testSuiteService;
    private final SuiteRunService suiteRunService;

    public TestSuiteController(TestSuiteService testSuiteService, SuiteRunService suiteRunService) {
        this.testSuiteService = testSuiteService;
        this.suiteRunService = suiteRunService;
    }

    @SignedIn
    @GetMapping
    public List<TestSuiteResponse> list() {
        return testSuiteService.findAll();
    }

    @RequiresPermission(value = Permission.VIEW, on = AccessTarget.SUITE)
    @GetMapping("/{id}")
    public TestSuiteResponse get(@PathVariable Long id) {
        return testSuiteService.findById(id);
    }

    @RequiresPermission(value = Permission.EDIT, on = AccessTarget.ANY_PROJECT)
    @PostMapping
    public ResponseEntity<TestSuiteResponse> create(@Valid @RequestBody TestSuiteRequest request) {
        TestSuiteResponse created = testSuiteService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public TestSuiteResponse update(@PathVariable Long id,
                                    @Valid @RequestBody TestSuiteRequest request) {
        return testSuiteService.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        testSuiteService.delete(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Takımı çalıştırır; her proje için seçilen ortamı kullanır. Testler kalsa da 200 döner; sonuç gövdedeki
     * "passed" alanındadır. İstek: {"environments": {"3": 7, "5": 12}, "variables": {...}}
     *
     * ?async=true (Faz 6a): beklemeden 202 + {"runId": 42, "status": "RUNNING"} döner; sonuç GET /api/runs/42.
     * Doğrulama hataları (404/400) ve sınır (429) yine hemen döner.
     *
     * ?trigger=CI (Faz 6b): çalıştırmayı bir CI işi başlattı; geçmişte "CI" diye görünür.
     */
    @RequiresPermission(value = Permission.RUN, on = AccessTarget.SUITE)
    @PostMapping("/{id}/run")
    public ResponseEntity<?> run(@PathVariable Long id,
                                 @RequestParam(defaultValue = "false") boolean async,
                                 @RequestParam(defaultValue = "MANUAL") RunTrigger trigger,
                                 @Valid @RequestBody MultiProjectRunRequest request) {
        RunOrigin origin = RunOrigin.requested(trigger);
        if (async) {
            return suiteRunService.start(id, request, origin).accepted();
        }
        return ResponseEntity.ok(suiteRunService.run(id, request, origin));
    }
}
