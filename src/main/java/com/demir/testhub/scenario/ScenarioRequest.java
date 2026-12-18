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

    /**
     * Bir adım. Türe göre doldurulan alanlar (bkz. StepRules):
     *   REQUEST       {"testCaseId": 4, "key": "login"}
     *   DELAY         {"type": "DELAY", "delayMs": 2000}
     *   SET_VARIABLE  {"type": "SET_VARIABLE", "key": "hesapla",
     *                  "assignments": [{"name": "beklenen", "formula": "{{steps.once.bakiye}} - {{data.tutar}}"}]}
     *   POLL          {"type": "POLL", "testCaseId": 9, "key": "durum",
     *                  "untilCondition": "{{steps.durum.status}} == 'COMPLETED'",
     *                  "pollIntervalMs": 2000, "pollTimeoutMs": 60000}
     * Her türde isteğe bağlı: "name" (görünen ad), "condition" (formül; true değilse adım atlanır) ve "phase".
     * Test adımlarında isteğe bağlı: "inputs" (girdi eşlemesi, ör. [{"name": "hesapNo",
     * "value": "{{steps.hesaplar.accountId}}"}]).
     *
     * @param type  tür; gönderilmezse REQUEST (V20 öncesi istemciler)
     * @param phase bölüm (V23): MAIN ana adım, CLEANUP temizlik adımı (senaryo nasıl biterse bitsin en sonda çalışır).
     *              Gönderilmezse MAIN. Temizlik adımları listenin sonunda olmalı.
     * @param key  adımın anahtarı ({{steps.key.x}}); boşsa testin adından / adımın adından üretilir
     */
    public record StepRequest(

            StepType type,

            StepPhase phase,

            Long testCaseId,

            @Size(max = 64, message = "Adım anahtarı en fazla 64 karakter olabilir")
            String key,

            @Size(max = 200, message = "Adım adı en fazla 200 karakter olabilir")
            String name,

            @Size(max = 1000, message = "Koşul en fazla 1000 karakter olabilir")
            String condition,

            Integer delayMs,

            @Size(max = 20, message = "Bir adımda en fazla 20 değişken atanabilir")
            List<@NotNull(message = "Atama boş olamaz") Assignment> assignments,

            @Size(max = 1000, message = "Sorgulama koşulu en fazla 1000 karakter olabilir")
            String untilCondition,

            Integer pollIntervalMs,

            Integer pollTimeoutMs,

            // Faz 7: test adımında testin değişkenlerine bu adıma özel değerler (bkz. StepInput).
            @Size(max = 30, message = "Bir adımda en fazla 30 girdi eşlenebilir")
            List<@NotNull(message = "Girdi boş olamaz") StepInput> inputs
    ) {

        public StepRequest {
            type = type == null ? StepType.REQUEST : type;
            phase = phase == null ? StepPhase.MAIN : phase;
        }

        /** Test adımı, yalnızca test ve anahtar (kısa biçim ve testler için). */
        public static StepRequest request(Long testCaseId, String key) {
            return new StepRequest(StepType.REQUEST, StepPhase.MAIN, testCaseId, key, null, null, null, null, null,
                    null, null, null);
        }
    }

    // "Compact constructor": record'un alanları atanmadan önce çalışır. Kısa biçim uzun biçime çevrilir; servis
    // hep "steps" ile çalışır. Eski istemciler defaultVariables göndermese de servis hep boş olmayan bir Map görsün.
    public ScenarioRequest {
        if ((steps == null || steps.isEmpty()) && testCaseIds != null) {
            steps = testCaseIds.stream().map(id -> StepRequest.request(id, null)).toList();
        }
        steps = steps == null ? List.of() : steps;
        defaultVariables = defaultVariables == null ? Map.of() : defaultVariables;
    }
}
