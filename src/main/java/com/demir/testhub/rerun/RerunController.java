package com.demir.testhub.rerun;

import com.demir.testhub.access.AccessTarget;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import com.demir.testhub.history.RunStartedResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Geçmişteki bir çalıştırmayı yeniden başlatır (Faz 6b):
 *   POST /api/runs/42/rerun                   → aynı ortam ve değişkenlerle tekrar
 *   POST /api/runs/42/rerun?onlyFailed=true   → test setinin yalnızca kalan (ve hiç çalışmamış) testleri
 *
 * Hep arka planda: 202 + {"runId": 57}; sonuç GET /api/runs/57. Asıl kayıt değişmez, yeni bir kayıt oluşur.
 *
 * 400: senaryoda/tek testte onlyFailed istendi ya da saklanmayan bir sır yeniden girilmeli.
 * 404: kayıt, test seti, senaryo ya da ortam artık yok. 409: çalıştırma sürüyor, kalan test yok ya da kayıt çok eski.
 * 429: aynı anda çalıştırma sınırı dolu.
 */
@RestController
@RequiresPermission(value = Permission.RUN, on = AccessTarget.RUN)
public class RerunController {

    private final RerunService rerunService;

    public RerunController(RerunService rerunService) {
        this.rerunService = rerunService;
    }

    // required = false: gövdesiz istek de geçerli (çoğu tekrarda yeni değişken gerekmez).
    @PostMapping("/api/runs/{id}/rerun")
    public ResponseEntity<RunStartedResponse> rerun(@PathVariable Long id,
                                                    @RequestParam(defaultValue = "false") boolean onlyFailed,
                                                    @Valid @RequestBody(required = false) RerunRequest request) {
        return rerunService.rerun(id, onlyFailed, request == null ? new RerunRequest(null) : request).accepted();
    }
}
