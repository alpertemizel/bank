package com.demir.testhub.suite;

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
 * Takımlar projenin alt kaynağı: /api/projects/{projectId}/test-suites
 * Çalıştırma: POST .../test-suites/{id}/run
 */
@RestController
@RequestMapping("/api/projects/{projectId}/test-suites")
public class TestSuiteController {

    private final TestSuiteService testSuiteService;
    private final SuiteRunService suiteRunService;

    public TestSuiteController(TestSuiteService testSuiteService, SuiteRunService suiteRunService) {
        this.testSuiteService = testSuiteService;
        this.suiteRunService = suiteRunService;
    }

    @GetMapping
    public List<TestSuiteResponse> list(@PathVariable Long projectId) {
        return testSuiteService.findAll(projectId);
    }

    @GetMapping("/{id}")
    public TestSuiteResponse get(@PathVariable Long projectId, @PathVariable Long id) {
        return testSuiteService.findById(projectId, id);
    }

    @PostMapping
    public ResponseEntity<TestSuiteResponse> create(@PathVariable Long projectId,
                                                    @Valid @RequestBody TestSuiteRequest request) {
        TestSuiteResponse created = testSuiteService.create(projectId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public TestSuiteResponse update(@PathVariable Long projectId, @PathVariable Long id,
                                    @Valid @RequestBody TestSuiteRequest request) {
        return testSuiteService.update(projectId, id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long id) {
        testSuiteService.delete(projectId, id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Takımı seçilen ortamda çalıştırır. Testler kalsa da 200 döner; sonuç gövdedeki "passed" alanındadır.
     * İstek gövdesi tek testle aynı: {"environmentId": 3, "variables": {...}}
     */
    @PostMapping("/{id}/run")
    public SuiteRunResponse run(@PathVariable Long projectId, @PathVariable Long id,
                                @Valid @RequestBody TestRunRequest request) {
        return suiteRunService.run(projectId, id, request);
    }
}
