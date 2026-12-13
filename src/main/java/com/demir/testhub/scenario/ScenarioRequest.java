package com.demir.testhub.scenario;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Senaryo oluşturma ve güncelleme isteği.
 *
 * {"name": "Ödeme yaşam döngüsü", "description": "...", "testCaseIds": [4, 7, 9, 7]}
 *
 * @param testCaseIds adımlar, çalışma sırasıyla. Aynı test birden fazla kez geçebilir.
 */
public record ScenarioRequest(

        @NotBlank(message = "Senaryo adı boş olamaz")
        @Size(max = 200, message = "Senaryo adı en fazla 200 karakter olabilir")
        String name,

        @Size(max = 2000, message = "Açıklama en fazla 2000 karakter olabilir")
        String description,

        // List<@NotNull Long>: listenin kendisi değil, İÇİNDEKİ her eleman için kural ("type-use" annotation).
        @NotEmpty(message = "Senaryoda en az bir adım olmalı")
        @Size(max = ScenarioRequest.MAX_STEPS, message = "Bir senaryoda en fazla " + ScenarioRequest.MAX_STEPS + " adım olabilir")
        List<@NotNull(message = "Adımda test seçilmeli") Long> testCaseIds
) {

    public static final int MAX_STEPS = 50;
}
