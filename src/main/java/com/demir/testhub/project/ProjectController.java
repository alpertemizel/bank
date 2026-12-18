package com.demir.testhub.project;

import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import com.demir.testhub.access.RequiresSystemAdmin;
import com.demir.testhub.access.SignedIn;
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
 * /api/projects altındaki REST uç noktaları.
 *
 * @RestController: dönen nesneler otomatik JSON'a çevrilir.
 * @PathVariable: URL'deki {id} parçasını parametreye bağlar.
 * @RequestBody: istek gövdesindeki JSON'u ProjectRequest'e çevirir; @Valid ile doğrular.
 *
 * Controller repository'ye dokunmaz; tüm iş ProjectService'te.
 */
@RestController
@RequiresPermission(Permission.VIEW)
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService projectService;

    public ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    // GET /api/projects → 200 + liste
    @SignedIn
    @GetMapping
    public List<ProjectResponse> list() {
        return projectService.findAll();
    }

    // GET /api/projects/5 → 200, yoksa 404
    @GetMapping("/{id}")
    public ProjectResponse get(@PathVariable Long id) {
        return projectService.findById(id);
    }

    // POST /api/projects → 201 Created + Location: /api/projects/{yeniId}
    @RequiresSystemAdmin
    @PostMapping
    public ResponseEntity<ProjectResponse> create(@Valid @RequestBody ProjectRequest request) {
        ProjectResponse created = projectService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    // PUT /api/projects/5 → 200, yoksa 404, isim çakışırsa 409
    @RequiresPermission(Permission.MANAGE)
    @PutMapping("/{id}")
    public ProjectResponse update(@PathVariable Long id, @Valid @RequestBody ProjectRequest request) {
        return projectService.update(id, request);
    }

    // DELETE /api/projects/5 → 204 No Content (gövdesiz), yoksa 404
    @RequiresSystemAdmin
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        projectService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
