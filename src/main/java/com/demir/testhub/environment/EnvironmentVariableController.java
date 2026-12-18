package com.demir.testhub.environment;

import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bir ortamın değişkenleri: /api/projects/{projectId}/environments/{environmentId}/variables
 *
 * Yalnızca PUT: listenin tamamı birlikte kaydedilir (ekrandaki tablo gibi). Okumak için ayrı GET yok; değişkenler
 * ortam yanıtında (EnvironmentResponse.variables) zaten var, gizli olanlar değersiz.
 */
@RestController
@RequiresPermission(Permission.MANAGE)
@RequestMapping("/api/projects/{projectId}/environments/{environmentId}/variables")
public class EnvironmentVariableController {

    private final EnvironmentVariableService variableService;

    public EnvironmentVariableController(EnvironmentVariableService variableService) {
        this.variableService = variableService;
    }

    // PUT → 200 + güncel ortam. Geçersiz ad/değer → 400, ortam yoksa 404.
    @PutMapping
    public EnvironmentResponse save(@PathVariable Long projectId, @PathVariable Long environmentId,
                                    @Valid @RequestBody EnvironmentVariablesRequest request) {
        return variableService.save(projectId, environmentId, request);
    }
}
