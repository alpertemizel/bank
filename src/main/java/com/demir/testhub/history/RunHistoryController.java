package com.demir.testhub.history;

import com.demir.testhub.access.AccessTarget;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import com.demir.testhub.access.SignedIn;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Çalıştırma geçmişi: /api/runs (V14'ten beri projelerden bağımsız; senaryolar birden çok projeye dokunabilir).
 *
 * Kayıtlar çalıştırma uç noktalarınca (test/senaryo/takım "run") otomatik yazılır; geçmiş elle eklenemez,
 * değiştirilemez. Tek yazma işlemi süren bir çalıştırmayı iptal etmek (Faz 6a).
 *
 * Örnekler:
 *   GET /api/runs                               → son 20 çalıştırma (her tür, tüm projeler)
 *   GET /api/runs?projectId=3                   → 3 numaralı projeye dokunan çalıştırmalar
 *   GET /api/runs?kind=SUITE&page=1             → takım çalıştırmaları, 2. sayfa
 *   GET /api/runs?kind=TEST&targetId=7          → 7 numaralı testin geçmişi
 *   GET /api/runs?status=RUNNING                → şu an süren çalıştırmalar
 *   GET /api/runs/42                            → 42 numaralı çalıştırmanın tüm sonucu (sürüyorsa ilerlemesi)
 *   GET /api/runs/42/snapshot                   → 42 numaralı çalıştırmanın kullandığı tanımlar (anlık görüntü)
 *   POST /api/runs/42/cancel                    → 42 numaralı çalıştırmayı iptal et
 */
@RestController
@RequiresPermission(value = Permission.VIEW, on = AccessTarget.RUN)
@RequestMapping("/api/runs")
public class RunHistoryController {

    private final RunHistoryService runHistoryService;

    public RunHistoryController(RunHistoryService runHistoryService) {
        this.runHistoryService = runHistoryService;
    }

    // @RequestParam(required = false): adresteki ?kind=... verilmezse null gelir.
    // Geçersiz bir kind ya da status (ör. ?kind=FOO) Spring tarafından 400 ile reddedilir.
    @SignedIn
    @GetMapping
    public RunPageResponse list(@RequestParam(required = false) Long projectId,
                                @RequestParam(required = false) RunKind kind,
                                @RequestParam(required = false) Long targetId,
                                @RequestParam(required = false) RunStatus status,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "" + RunHistoryService.DEFAULT_PAGE_SIZE) int size) {
        return runHistoryService.list(projectId, kind, targetId, status, page, size);
    }

    @GetMapping("/{id}")
    public RunDetailResponse get(@PathVariable Long id) {
        return runHistoryService.findById(id);
    }

    /** Çalıştırmada kullanılan tanımların kopyası (V24) ve karşılaştırma için önceki çalıştırmanın numarası. */
    @GetMapping("/{id}/snapshot")
    public RunSnapshotResponse snapshot(@PathVariable Long id) {
        return runHistoryService.findSnapshot(id);
    }

    /**
     * Süren çalıştırmayı iptal eder (Faz 6a). 202 Accepted: istek alındı ama çalıştırma hemen durmaz; sürmekte olan
     * istek biter, kalan adımlar çalıştırılmaz, temizlik adımları yine çalışır. Son durum (CANCELLED) birkaç saniye
     * içinde GET /api/runs/{id}'de görünür.
     *
     * 404: kayıt yok. 409: çalıştırma zaten bitmiş ya da bu sunucuda çalışmıyor.
     */
    @RequiresPermission(value = Permission.RUN, on = AccessTarget.RUN)
    @PostMapping("/{id}/cancel")
    public ResponseEntity<RunSummaryResponse> cancel(@PathVariable Long id) {
        return ResponseEntity.accepted().body(runHistoryService.cancel(id));
    }
}
