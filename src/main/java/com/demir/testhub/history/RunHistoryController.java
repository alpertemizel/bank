package com.demir.testhub.history;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Çalıştırma geçmişi: /api/runs (V14'ten beri projelerden bağımsız; senaryolar birden çok projeye dokunabilir).
 *
 * Yalnızca okuma var. Kayıtlar çalıştırma uç noktalarınca (test/senaryo/takım "run") otomatik yazılır;
 * geçmiş elle eklenemez, değiştirilemez.
 *
 * Örnekler:
 *   GET /api/runs                               → son 20 çalıştırma (her tür, tüm projeler)
 *   GET /api/runs?projectId=3                   → 3 numaralı projeye dokunan çalıştırmalar
 *   GET /api/runs?kind=SUITE&page=1             → takım çalıştırmaları, 2. sayfa
 *   GET /api/runs?kind=TEST&targetId=7          → 7 numaralı testin geçmişi
 *   GET /api/runs/42                            → 42 numaralı çalıştırmanın tüm sonucu
 *   GET /api/runs/42/snapshot                   → 42 numaralı çalıştırmanın kullandığı tanımlar (anlık görüntü)
 */
@RestController
@RequestMapping("/api/runs")
public class RunHistoryController {

    private final RunHistoryService runHistoryService;

    public RunHistoryController(RunHistoryService runHistoryService) {
        this.runHistoryService = runHistoryService;
    }

    // @RequestParam(required = false): adresteki ?kind=... verilmezse null gelir.
    // Geçersiz bir kind (ör. ?kind=FOO) Spring tarafından 400 ile reddedilir.
    @GetMapping
    public RunPageResponse list(@RequestParam(required = false) Long projectId,
                                @RequestParam(required = false) RunKind kind,
                                @RequestParam(required = false) Long targetId,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "" + RunHistoryService.DEFAULT_PAGE_SIZE) int size) {
        return runHistoryService.list(projectId, kind, targetId, page, size);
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
}
