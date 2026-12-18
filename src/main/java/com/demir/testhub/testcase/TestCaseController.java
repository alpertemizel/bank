package com.demir.testhub.testcase;

import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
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

/** Test case'ler projenin alt kaynağı: /api/projects/{projectId}/test-cases */
@RestController
@RequiresPermission(Permission.EDIT)
@RequestMapping("/api/projects/{projectId}/test-cases")
public class TestCaseController {

    private final TestCaseService testCaseService;

    public TestCaseController(TestCaseService testCaseService) {
        this.testCaseService = testCaseService;
    }

    @RequiresPermission(Permission.VIEW)
    @GetMapping
    public List<TestCaseResponse> list(@PathVariable Long projectId) {
        return testCaseService.findAll(projectId);
    }

    @RequiresPermission(Permission.VIEW)
    @GetMapping("/{id}")
    public TestCaseResponse get(@PathVariable Long projectId, @PathVariable Long id) {
        return testCaseService.findById(projectId, id);
    }

    // 201 + Location: /api/projects/1/test-cases/{yeniId}
    @PostMapping
    public ResponseEntity<TestCaseResponse> create(@PathVariable Long projectId,
                                                   @Valid @RequestBody TestCaseRequest request) {
        TestCaseResponse created = testCaseService.create(projectId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public TestCaseResponse update(@PathVariable Long projectId, @PathVariable Long id,
                                   @Valid @RequestBody TestCaseRequest request) {
        return testCaseService.update(projectId, id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long id) {
        testCaseService.delete(projectId, id);
        return ResponseEntity.noContent().build();
    }
}
