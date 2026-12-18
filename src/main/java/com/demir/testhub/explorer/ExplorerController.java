package com.demir.testhub.explorer;

import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import com.demir.testhub.execution.ExchangeView;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API Explorer: /api/projects/{projectId}/explorer
 *
 * Yanıt kodları:
 * - 200: istek hedefe ulaştı. Hedefin kendi durum kodu (404, 500 dahil) gövdedeki "status" alanında.
 * - 400: istek hatalı veya adres izinli değil (SSRF koruması).
 * - 404: proje ya da ortam yok.
 * - 502 / 504: hedefe ulaşılamadı / zamanında yanıt vermedi.
 */
@RestController
@RequiresPermission(Permission.EDIT)
@RequestMapping("/api/projects/{projectId}/explorer")
public class ExplorerController {

    private final ExplorerService explorerService;

    public ExplorerController(ExplorerService explorerService) {
        this.explorerService = explorerService;
    }

    @PostMapping("/send")
    public ExchangeView send(@PathVariable Long projectId, @Valid @RequestBody ExplorerRequest request) {
        return explorerService.send(projectId, request);
    }
}
