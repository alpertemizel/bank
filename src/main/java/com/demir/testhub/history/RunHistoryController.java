package com.demir.testhub.history;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Çalıştırma geçmişi: /api/projects/{projectId}/runs
 *
 * Yalnızca okuma var. Kayıtlar çalıştırma uç noktalarınca (test/senaryo/takım "run") otomatik yazılır;
 * geçmiş elle eklenemez, değiştirilemez.
 *
 * Örnekler:
 *   GET .../runs                               → son 20 çalıştırma (her tür)
 *   GET .../runs?kind=SUITE&page=1             → takım çalıştırmaları, 2. sayfa
 *   GET .../runs?kind=TEST&targetId=7          → 7 numaralı testin geçmişi
 *   GET .../runs/42                            → 42 numaralı çalıştırmanın tüm sonucu
 */
@RestController
@RequestMapping("/api/projects/{projectId}/runs")
public class RunHistoryController {

    private final RunHistoryService runHistoryService;

    public RunHistoryController(RunHistoryService runHistoryService) {
        this.runHistoryService = runHistoryService;
    }

    // @RequestParam(required = false): adresteki ?kind=... verilmezse null gelir.
    // Geçersiz bir kind (ör. ?kind=FOO) Spring tarafından 400 ile reddedilir.
    @GetMapping
    public RunPageResponse list(@PathVariable Long projectId,
                                @RequestParam(required = false) RunKind kind,
                                @RequestParam(required = false) Long targetId,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "" + RunHistoryService.DEFAULT_PAGE_SIZE) int size) {
        return runHistoryService.list(projectId, kind, targetId, page, size);
    }

    @GetMapping("/{id}")
    public RunDetailResponse get(@PathVariable Long projectId, @PathVariable Long id) {
        return runHistoryService.findById(projectId, id);
    }
}
