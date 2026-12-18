package com.demir.testhub.history;

import com.fasterxml.jackson.annotation.JsonRawValue;

import java.time.Instant;

/**
 * Bir çalıştırmanın anlık görüntüsü: GET /api/runs/{id}/snapshot.
 *
 * @param runId             çalıştırmanın numarası
 * @param previousRunId     aynı testin/senaryonun/takımın bir önceki kopyalı çalıştırması; yoksa null. Ekran bu
 *                          numarayla önceki kopyayı da çekip ikisini karşılaştırır.
 * @param previousStartedAt o önceki çalıştırmanın başlangıç zamanı; yoksa null
 * @param snapshot          kopyanın kendisi (testrun.RunSnapshot yapısında JSON). Çalıştırma kopya saklanmaya
 *                          başlamadan (V24) önce yapıldıysa null. @JsonRawValue: metin değil JSON nesnesi olarak
 *                          yazılır (bkz. RunDetailResponse).
 */
public record RunSnapshotResponse(
        long runId,
        Long previousRunId,
        Instant previousStartedAt,
        @JsonRawValue String snapshot
) {
}
