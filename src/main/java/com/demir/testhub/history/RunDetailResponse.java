package com.demir.testhub.history;

import com.fasterxml.jackson.annotation.JsonRawValue;

/**
 * Bir çalıştırmanın tamamı: özet + sonuç.
 *
 * result, çalıştırma anında ekrana dönen JSON'un aynısıdır (kind'a göre TestRunResponse,
 * ScenarioRunResponse ya da SuiteRunResponse yapısında). Böylece ekran eski bir sonucu, yeni
 * çalıştırmanın sonucunu gösteren bileşenlerle aynen gösterebilir.
 *
 * @JsonRawValue: result zaten JSON metni. Bu işaret olmasa Jackson onu tırnak içinde bir metin
 * ("{\"passed\":true...}") olarak yazardı; işaretle metni olduğu gibi, JSON nesnesi olarak yazar.
 */
public record RunDetailResponse(
        RunSummaryResponse summary,
        @JsonRawValue String result
) {
}
