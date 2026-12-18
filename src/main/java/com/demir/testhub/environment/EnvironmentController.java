package com.demir.testhub.environment;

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

/**
 * Ortamlar bir projenin alt kaynağıdır, bu yüzden yol iç içe:
 * /api/projects/{projectId}/environments
 *
 * Sınıf seviyesindeki @RequestMapping'de {projectId} var; her metot onu @PathVariable ile alır.
 */
@RestController
@RequiresPermission(Permission.VIEW)
@RequestMapping("/api/projects/{projectId}/environments")
public class EnvironmentController {

    private final EnvironmentService environmentService;

    public EnvironmentController(EnvironmentService environmentService) {
        this.environmentService = environmentService;
    }

    // GET /api/projects/1/environments → 200 + liste, proje yoksa 404
    @GetMapping
    public List<EnvironmentResponse> list(@PathVariable Long projectId) {
        return environmentService.findAll(projectId);
    }

    // GET /api/projects/1/environments/3 → 200, yoksa (veya başka projenin ortamıysa) 404
    @GetMapping("/{id}")
    public EnvironmentResponse get(@PathVariable Long projectId, @PathVariable Long id) {
        return environmentService.findById(projectId, id);
    }

    // POST /api/projects/1/environments → 201 + Location: /api/projects/1/environments/{yeniId}
    @RequiresPermission(Permission.MANAGE)
    @PostMapping
    public ResponseEntity<EnvironmentResponse> create(@PathVariable Long projectId,
                                                      @Valid @RequestBody EnvironmentRequest request) {
        EnvironmentResponse created = environmentService.create(projectId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    // PUT /api/projects/1/environments/3 → 200, yoksa 404, isim çakışırsa 409
    @RequiresPermission(Permission.MANAGE)
    @PutMapping("/{id}")
    public EnvironmentResponse update(@PathVariable Long projectId, @PathVariable Long id,
                                      @Valid @RequestBody EnvironmentRequest request) {
        return environmentService.update(projectId, id, request);
    }

    // DELETE /api/projects/1/environments/3 → 204, yoksa 404
    @RequiresPermission(Permission.MANAGE)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long id) {
        environmentService.delete(projectId, id);
        return ResponseEntity.noContent().build();
    }
}
