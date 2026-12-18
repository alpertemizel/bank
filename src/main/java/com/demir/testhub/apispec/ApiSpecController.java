package com.demir.testhub.apispec;

import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * Bir projenin API tanımları (OpenAPI/Swagger dosyaları): /api/projects/{projectId}/api-specs
 */
@RestController
@RequiresPermission(Permission.VIEW)
@RequestMapping("/api/projects/{projectId}/api-specs")
public class ApiSpecController {

    private final ApiSpecService apiSpecService;

    public ApiSpecController(ApiSpecService apiSpecService) {
        this.apiSpecService = apiSpecService;
    }

    @GetMapping
    public List<ApiSpecResponse> list(@PathVariable Long projectId) {
        return apiSpecService.findAll(projectId);
    }

    @GetMapping("/{id}")
    public ApiSpecResponse get(@PathVariable Long projectId, @PathVariable Long id) {
        return apiSpecService.findById(projectId, id);
    }

    @GetMapping("/{id}/endpoints")
    public List<ApiEndpointResponse> endpoints(@PathVariable Long projectId, @PathVariable Long id) {
        return apiSpecService.findEndpoints(projectId, id);
    }

    /**
     * Dosya yükleme. Gövde JSON değil "multipart/form-data": tarayıcının dosya göndermek için
     * kullandığı biçim. consumes = bu metot sadece o biçimdeki istekleri kabul eder.
     * @RequestParam("file"): formdaki "file" adlı alanı MultipartFile olarak alır.
     *
     * POST /api/projects/1/api-specs → 201 + Location: /api/projects/1/api-specs/{yeniId}
     */
    @RequiresPermission(Permission.EDIT)
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiSpecResponse> importSpec(@PathVariable Long projectId,
                                                      @RequestParam("file") MultipartFile file) {
        ApiSpecResponse created = apiSpecService.importSpec(projectId, file);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @RequiresPermission(Permission.EDIT)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long id) {
        apiSpecService.delete(projectId, id);
        return ResponseEntity.noContent().build();
    }
}
