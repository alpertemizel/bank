package com.demir.testhub.history;

import org.springframework.http.ResponseEntity;

import java.net.URI;

/**
 * Arka planda başlatılan çalıştırmanın yanıtı (?async=true, Faz 6a): yalnızca numarası. Sonucu
 * GET /api/runs/{runId} ile izlenir; status RUNNING'den çıkınca sonuç da oradadır.
 */
public record RunStartedResponse(long runId, RunStatus status) {

    /**
     * HTTP 202 Accepted: "istek alındı, iş sürüyor". Location başlığı çalıştırmanın izleneceği adresi söyler
     * (REST'te uzun süren işlerin alışılmış biçimi).
     */
    public ResponseEntity<RunStartedResponse> accepted() {
        return ResponseEntity.accepted().location(URI.create("/api/runs/" + runId)).body(this);
    }
}
