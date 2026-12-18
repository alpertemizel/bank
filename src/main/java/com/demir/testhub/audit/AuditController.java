package com.demir.testhub.audit;

import com.demir.testhub.access.SignedIn;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Denetim kaydı: /api/audit-events
 *
 * Proje altında (/api/projects/{id}/...) DEĞİL: silinmiş projelerin kayıtları da görülebilmeli,
 * proje silindikten sonra /api/projects/{id} adresi artık 404 verir. Proje filtresi sorgu parametresiyle.
 * Yalnızca okuma var; kayıtlar servisler tarafından otomatik yazılır, elle eklenemez/değiştirilemez.
 * Tamamını yalnızca sistem yöneticisi görür; API yöneticisi kendi API'sininkini (?projectId=) görebilir.
 *
 *   GET /api/audit-events                 → tüm projelerin son 50 olayı
 *   GET /api/audit-events?projectId=3     → 3 numaralı projenin olayları
 */
@RestController
@SignedIn(token = false)
@RequestMapping("/api/audit-events")
public class AuditController {

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping
    public AuditPageResponse list(@RequestParam(required = false) Long projectId,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "" + AuditService.DEFAULT_PAGE_SIZE) int size) {
        return auditService.list(projectId, page, size);
    }
}
