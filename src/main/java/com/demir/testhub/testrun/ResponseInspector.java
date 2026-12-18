package com.demir.testhub.testrun;

import com.demir.testhub.execution.Execution;
import com.demir.testhub.variable.TypedValue;
import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.InvalidJsonException;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.JsonPathException;
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.spi.json.Jackson3JsonProvider;
import com.jayway.jsonpath.spi.mapper.Jackson3MappingProvider;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

/**
 * Yanıttan değer okur: durum kodu, süre, başlık, gövde ya da JSONPath ile bir JSON alanı.
 * Doğrulamalar ve değişken çekme ikisi de bunu kullanır.
 *
 * JSONPath: JSON içinde yol tarifi. "$" kök, ".ad" alan, "[0]" dizinin ilk elemanı. Ör.
 *   {"data": {"items": [{"id": 7}]}}  →  $.data.items[0].id  =  7
 *
 * Gövde JSON olarak yalnızca bir kez, ilk gerektiğinde ayrıştırılır (parse).
 *
 * Ondalık sayılar BigDecimal olarak okunur (Faz 5b-2): {"balance": 50000.00} → 50000.00, kuruşuyla ve yazıldığı
 * ölçekle. Kütüphanenin varsayılan ayrıştırıcısı (json-smart) bunları double'a çeviriyordu: 50000.00 → 50000.0,
 * 0.1 gibi değerler de ikilik sistemde tam tutulamadığından formüllerde kuruş kayabiliyordu.
 */
class ResponseInspector {

    /**
     * JSONPath'in JSON okuyucusu: Jackson 3, ondalıkları BigDecimal'e çeviren ayarla (USE_BIG_DECIMAL_FOR_FLOATS).
     * Configuration değişmez (immutable) ve iş parçacığı güvenli; bir kez kurulup her yanıtta kullanılır.
     */
    static final Configuration JSON = jsonConfiguration();

    private static Configuration jsonConfiguration() {
        JsonMapper mapper = JsonMapper.builder()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .build();
        return Configuration.builder()
                .jsonProvider(new Jackson3JsonProvider(mapper))
                .mappingProvider(new Jackson3MappingProvider(mapper))
                .build();
    }

    /**
     * Okunan değer.
     *
     * @param present alan/başlık var mı (JSON'da değeri null olan alan da "var" sayılır)
     * @param value   metin hali; sayılar "10.5", nesne/diziler JSON metni olarak
     * @param problem değer okunamadıysa nedeni (ör. gövde JSON değil); bu durumda doğrulama başarısız
     * @param typed   değer ve türü (Faz 2): JSONPath ile okunan sayı sayı olarak kalır. Yanıttan çekilen değişken
     *                sonraki bir JSON gövdede "{{x}}" ile kullanılınca türüyle yazılsın diye. Değer yoksa null.
     */
    record Actual(boolean present, String value, String problem, TypedValue typed) {

        static Actual of(String value) {
            return new Actual(true, value, null, TypedValue.text(value));
        }

        static Actual missing() {
            return new Actual(false, null, null, null);
        }

        static Actual problem(String problem) {
            return new Actual(false, null, problem, null);
        }
    }

    private final Execution execution;
    private final String body;
    private DocumentContext json;
    private String jsonProblem;

    ResponseInspector(Execution execution) {
        this.execution = execution;
        this.body = execution.bodyText();
    }

    Actual status() {
        return Actual.of(String.valueOf(execution.response().status()));
    }

    Actual responseTime() {
        return Actual.of(String.valueOf(execution.response().durationMs()));
    }

    Actual header(String name) {
        String value = execution.response().firstHeader(name);
        return value == null ? Actual.missing() : Actual.of(value);
    }

    Actual body() {
        return body == null ? Actual.problem("Yanıt gövdesi metin değil") : Actual.of(body);
    }

    Actual jsonPath(String path) {
        DocumentContext document = parseJson();
        if (document == null) {
            return Actual.problem(jsonProblem);
        }
        try {
            Object value = document.read(path);
            String text = asText(value);
            return new Actual(true, text, null, TypedValue.fromJson(value, text));
        } catch (PathNotFoundException e) {
            return Actual.missing();
        } catch (JsonPathException e) {
            return Actual.problem("JSONPath okunamadı: " + e.getMessage());
        }
    }

    private DocumentContext parseJson() {
        if (json == null && jsonProblem == null) {
            if (execution.response().truncated()) {
                jsonProblem = "Yanıt boyut sınırını aştığı için kesildi; JSON okunamıyor";
            } else if (body == null || body.isBlank()) {
                jsonProblem = "Yanıt gövdesi boş veya metin değil";
            } else {
                try {
                    json = JsonPath.using(JSON).parse(body);
                } catch (InvalidJsonException | IllegalArgumentException e) {
                    jsonProblem = "Yanıt gövdesi geçerli JSON değil";
                }
            }
        }
        return json;
    }

    // String olduğu gibi; null → "null"; sayı/boolean → "10.50" / "true"; nesne ve dizi → JSON metni.
    private static String asText(Object value) {
        return switch (value) {
            case null -> "null";
            case BigDecimal d -> TypedValue.numberText(d);
            case String s -> s;
            case Number n -> n.toString();
            case Boolean b -> b.toString();
            default -> JSON.jsonProvider().toJson(value);
        };
    }
}
