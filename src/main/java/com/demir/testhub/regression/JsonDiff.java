package com.demir.testhub.regression;

import com.demir.testhub.testcase.IgnorePath;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * İki yanıtı karşılaştırır: durum kodu + gövde.
 *
 * Gövdelerin ikisi de JSON ise alan alan gezilir ("yapısal karşılaştırma"): metin olarak değil, anlam olarak
 * karşılaştırılır. Böylece alanların sırası, boşluklar ya da 10.5 / 10.50 yazım farkı regresyon sayılmaz.
 * Diziler sıra sıra karşılaştırılır (0. eleman 0. elemanla).
 *
 * Gövde JSON değilse metin olarak birebir karşılaştırılır.
 *
 * Bu sınıfın durumu (state) yok, veritabanına da dokunmaz: kolayca birim testi yazılabilir.
 */
final class JsonDiff {

    /** Ekranı ve geçmiş kaydını şişirmemek için en fazla bu kadar fark listelenir. */
    static final int MAX_DIFFERENCES = 100;
    private static final int MAX_VALUE_LENGTH = 200;

    /**
     * @param differences bulunan farklar (en fazla MAX_DIFFERENCES)
     * @param truncated   daha fazla fark vardı, liste kesildi
     */
    record Result(List<Difference> differences, boolean truncated) {
    }

    private final JsonMapper jsonMapper;
    private final List<IgnorePath> ignorePaths;
    private final List<Difference> differences = new ArrayList<>();
    private boolean truncated;

    private JsonDiff(JsonMapper jsonMapper, List<IgnorePath> ignorePaths) {
        this.jsonMapper = jsonMapper;
        this.ignorePaths = ignorePaths;
    }

    static Result compare(JsonMapper jsonMapper, List<IgnorePath> ignorePaths,
                          int expectedStatus, String expectedBody, int actualStatus, String actualBody) {
        JsonDiff diff = new JsonDiff(jsonMapper, ignorePaths);
        diff.run(expectedStatus, expectedBody, actualStatus, actualBody);
        return new Result(List.copyOf(diff.differences), diff.truncated);
    }

    private void run(int expectedStatus, String expectedBody, int actualStatus, String actualBody) {
        if (expectedStatus != actualStatus) {
            add(DifferenceType.STATUS_CHANGED, "status", String.valueOf(expectedStatus), String.valueOf(actualStatus));
        }
        String expected = expectedBody == null ? "" : expectedBody;
        String actual = actualBody == null ? "" : actualBody;
        JsonNode expectedJson = parse(expected);
        JsonNode actualJson = parse(actual);
        if (expectedJson != null && actualJson != null) {
            compareNodes(new ArrayList<>(), expectedJson, actualJson);
        } else if (!expected.equals(actual)) {
            // Biri JSON diğeri değil ya da ikisi de düz metin: gövdenin tamamı tek fark.
            add(DifferenceType.BODY_CHANGED, "body", shorten(expected), shorten(actual));
        }
    }

    /** Gövde JSON değilse (ya da boşsa) null. */
    private JsonNode parse(String body) {
        if (body.isBlank()) {
            return null;
        }
        try {
            return jsonMapper.readTree(body);
        } catch (JacksonException e) {
            return null;
        }
    }

    // path: o an bakılan yer, ör. [data, items, 0]. Gezerken eklenip çıkarılır (tek liste, kopya yok).
    private void compareNodes(List<Object> path, JsonNode expected, JsonNode actual) {
        if (isIgnored(path)) {
            return;
        }
        if (expected.isObject() && actual.isObject()) {
            for (Map.Entry<String, JsonNode> field : expected.properties()) {
                path.add(field.getKey());
                JsonNode other = actual.get(field.getKey());
                if (other == null) {
                    addUnlessIgnored(path, DifferenceType.MISSING, field.getValue(), null);
                } else {
                    compareNodes(path, field.getValue(), other);
                }
                path.removeLast();
            }
            for (Map.Entry<String, JsonNode> field : actual.properties()) {
                if (!expected.has(field.getKey())) {
                    path.add(field.getKey());
                    addUnlessIgnored(path, DifferenceType.ADDED, null, field.getValue());
                    path.removeLast();
                }
            }
        } else if (expected.isArray() && actual.isArray()) {
            int common = Math.min(expected.size(), actual.size());
            for (int i = 0; i < Math.max(expected.size(), actual.size()); i++) {
                path.add(i);
                if (i < common) {
                    compareNodes(path, expected.get(i), actual.get(i));
                } else if (i < expected.size()) {
                    addUnlessIgnored(path, DifferenceType.MISSING, expected.get(i), null);
                } else {
                    addUnlessIgnored(path, DifferenceType.ADDED, null, actual.get(i));
                }
                path.removeLast();
            }
        } else if (expected.getNodeType() != actual.getNodeType()) {
            add(DifferenceType.TYPE_CHANGED, IgnorePath.render(path), describe(expected), describe(actual));
        } else if (!sameValue(expected, actual)) {
            add(DifferenceType.CHANGED, IgnorePath.render(path), describe(expected), describe(actual));
        }
    }

    // Sayılar değer olarak karşılaştırılır: 10.5 ile 10.50 aynıdır. Diğerleri (metin, true/false, null) birebir.
    private static boolean sameValue(JsonNode expected, JsonNode actual) {
        if (expected.isNumber() && actual.isNumber()) {
            return expected.decimalValue().compareTo(actual.decimalValue()) == 0;
        }
        return Objects.equals(expected, actual);
    }

    private boolean isIgnored(List<Object> path) {
        for (IgnorePath ignore : ignorePaths) {
            if (ignore.covers(path)) {
                return true;
            }
        }
        return false;
    }

    private void addUnlessIgnored(List<Object> path, DifferenceType type, JsonNode expected, JsonNode actual) {
        if (!isIgnored(path)) {
            add(type, IgnorePath.render(path), describe(expected), describe(actual));
        }
    }

    private void add(DifferenceType type, String path, String expected, String actual) {
        if (differences.size() >= MAX_DIFFERENCES) {
            truncated = true;
            return;
        }
        differences.add(new Difference(type, path, expected, actual));
    }

    // JSON yazımıyla: metin "ACTIVE" tırnaklı, sayı 10.5 tırnaksız. Böylece "1" ile 1 farkı da görünür.
    private static String describe(JsonNode node) {
        return node == null ? null : shorten(node.toString());
    }

    private static String shorten(String value) {
        if (value.length() <= MAX_VALUE_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_VALUE_LENGTH) + "… (" + value.length() + " karakter)";
    }
}
