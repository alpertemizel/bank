package com.demir.testhub.scenario;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Senaryo oluşturma ve güncelleme isteği.
 *
 * {"name": "Ödeme yaşam döngüsü", "description": "...", "testCaseIds": [4, 7, 9, 7],
 *  "defaultVariables": {"musteriNo": "1000123"}}
 *
 * @param testCaseIds      adımlar, çalışma sırasıyla. Aynı test birden fazla kez geçebilir.
 * @param defaultVariables varsayılan başlangıç değişkenleri; çalıştırırken girilen değer bunun üzerine yazar.
 *                         Düz metin saklanır: adı token/şifre gibi olan değişken kabul edilmez. Gönderilmezse boş.
 * @param datasetId        bağlanacak veri seti (V18), yoksa null. Bağlıysa senaryo her satır için bir kez çalışır;
 *                         adımların {{data.x}} ile kullandığı her sütun veri setinde olmalı.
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
        List<@NotNull(message = "Adımda test seçilmeli") Long> testCaseIds,

        @Size(max = 100, message = "En fazla 100 varsayılan değişken olabilir")
        Map<String, String> defaultVariables,

        Long datasetId
) {

    public static final int MAX_STEPS = 50;

    // "Compact constructor": record'un alanları atanmadan önce çalışır. Eski istemciler bu alanı göndermese de
    // servis hep boş olmayan bir Map görsün.
    public ScenarioRequest {
        defaultVariables = defaultVariables == null ? Map.of() : defaultVariables;
    }
}
