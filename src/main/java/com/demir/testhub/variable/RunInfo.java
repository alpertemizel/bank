package com.demir.testhub.variable;

import java.time.Instant;

/**
 * {{run.*}} değerleri: çalıştırmanın kendisi hakkında bilgi.
 *
 *   run.id         geçmişteki kayıt numarası (#207). Ör. "X-Correlation-Id: testhub-{{run.id}}" başlığıyla hedef
 *                  servisin loglarında bu çalıştırmanın istekleri bulunabilir.
 *   run.iteration  veri setli senaryoda kaçıncı satır (1'den başlar); veri seti yoksa 1
 *   run.startedAt  çalıştırmanın başladığı an, ISO-8601
 *
 * @param id geçmiş kaydının numarası; çalıştırma başında ayrılır (RunHistoryService.reserveId)
 */
public record RunInfo(long id, int iteration, Instant startedAt) {

    public RunInfo withIteration(int iteration) {
        return new RunInfo(id, iteration, startedAt);
    }

    TypedValue value(String field) {
        return switch (field) {
            case "id" -> TypedValue.number(String.valueOf(id));
            case "iteration" -> TypedValue.number(String.valueOf(iteration));
            case "startedAt" -> TypedValue.text(startedAt.toString());
            default -> null;
        };
    }
}
