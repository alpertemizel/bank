package com.demir.testhub.scenario;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Senaryo oluşturma ve güncelleme isteği. Adımlar iki biçimde verilebilir:
 *
 * Uzun biçim (ekran bunu gönderir), her adımın anahtarıyla:
 *   {"name": "Ödeme yaşam döngüsü", "steps": [{"testCaseId": 4, "key": "login"}, {"testCaseId": 7, "key": "pay"}],
 *    "defaultVariables": {"musteriNo": "1000123"}}
 *
 * Kısa biçim, yalnızca testler (anahtarlar testlerin adından üretilir: "Token al" → "tokenAl"):
 *   {"name": "Ödeme yaşam döngüsü", "testCaseIds": [4, 7, 9, 7]}
 *
 * @param steps            adımlar, çalışma sırasıyla. Aynı test birden fazla kez geçebilir. key boşsa üretilir.
 * @param testCaseIds      kısa biçim; steps verilmişse kullanılmaz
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

        // List<@Valid ...>: listenin kendisi değil, İÇİNDEKİ her eleman için kural ("type-use" annotation).
        List<@NotNull(message = "Adım boş olamaz") @Valid StepRequest> steps,

        List<@NotNull(message = "Adımda test seçilmeli") Long> testCaseIds,

        @Size(max = 100, message = "En fazla 100 varsayılan değişken olabilir")
        Map<String, String> defaultVariables,

        Long datasetId
) {

    public static final int MAX_STEPS = 50;

    /** @param key adımın anahtarı ({{steps.key.x}}); boşsa testin adından üretilir */
    public record StepRequest(

            @NotNull(message = "Adımda test seçilmeli")
            Long testCaseId,

            @Size(max = 64, message = "Adım anahtarı en fazla 64 karakter olabilir")
            String key
    ) {
    }

    // "Compact constructor": record'un alanları atanmadan önce çalışır. Kısa biçim uzun biçime çevrilir; servis
    // hep "steps" ile çalışır. Eski istemciler defaultVariables göndermese de servis hep boş olmayan bir Map görsün.
    public ScenarioRequest {
        if ((steps == null || steps.isEmpty()) && testCaseIds != null) {
            steps = testCaseIds.stream().map(id -> new StepRequest(id, null)).toList();
        }
        steps = steps == null ? List.of() : steps;
        defaultVariables = defaultVariables == null ? Map.of() : defaultVariables;
    }
}
