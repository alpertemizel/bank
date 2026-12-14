package com.demir.testhub.regression;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.testcase.IgnorePath;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Karşılaştırma motorunun birim testi: Spring ya da veritabanı yok, yalnızca iki yanıt ve sonuç.
 */
class JsonDiffTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static JsonDiff.Result diff(String expected, String actual, String... ignore) {
        List<IgnorePath> paths = Arrays.stream(ignore).map(IgnorePath::parse).toList();
        return JsonDiff.compare(JSON, paths, 200, expected, 200, actual);
    }

    @Test
    void sameJsonWithDifferentOrderSpacingAndNumberFormatHasNoDifferences() {
        JsonDiff.Result result = diff("{\"a\": 1, \"b\": {\"c\": 10.5}}", "{\"b\":{\"c\":10.50},\"a\":1}");

        assertThat(result.differences()).isEmpty();
    }

    @Test
    void reportsMissingAddedChangedAndTypeChangedWithPaths() {
        JsonDiff.Result result = diff("""
                {"id": "PAY-1", "status": "COMPLETED", "amount": 10, "fee": 1,
                 "customer": {"name": "Ali", "tier": "GOLD"}, "items": [{"sku": "A"}, {"sku": "B"}]}
                """, """
                {"id": "PAY-1", "status": "FAILED", "amount": "10", "currency": "TRY",
                 "customer": {"name": "Ali"}, "items": [{"sku": "A"}]}
                """);

        assertThat(result.differences())
                .extracting(Difference::type, Difference::path, Difference::expected, Difference::actual)
                .containsExactlyInAnyOrder(
                        tuple(DifferenceType.CHANGED, "$.status", "\"COMPLETED\"", "\"FAILED\""),
                        tuple(DifferenceType.TYPE_CHANGED, "$.amount", "10", "\"10\""),
                        tuple(DifferenceType.MISSING, "$.fee", "1", null),
                        tuple(DifferenceType.MISSING, "$.customer.tier", "\"GOLD\"", null),
                        tuple(DifferenceType.MISSING, "$.items[1]", "{\"sku\":\"B\"}", null),
                        tuple(DifferenceType.ADDED, "$.currency", null, "\"TRY\""));
    }

    @Test
    void ignoredPathsAndTheirChildrenAreSkipped() {
        JsonDiff.Result result = diff("""
                {"id": "a1", "meta": {"traceId": "t1", "at": "10:00"}, "items": [{"id": 1, "v": "x"}, {"id": 2, "v": "y"}]}
                """, """
                {"id": "b2", "meta": {"traceId": "t2"}, "items": [{"id": 9, "v": "x"}, {"id": 8, "v": "z"}]}
                """, "$.id", "$.meta", "$.items[*].id");

        assertThat(result.differences())
                .extracting(Difference::type, Difference::path)
                .containsExactly(tuple(DifferenceType.CHANGED, "$.items[1].v"));
    }

    @Test
    void statusChangeAndPlainTextBodiesAreCompared() {
        JsonDiff.Result result = JsonDiff.compare(JSON, List.of(), 200, "OK", 503, "Service Unavailable");

        assertThat(result.differences())
                .extracting(Difference::type, Difference::path)
                .containsExactly(tuple(DifferenceType.STATUS_CHANGED, "status"), tuple(DifferenceType.BODY_CHANGED, "body"));
    }

    @Test
    void differenceListIsCapped() {
        StringBuilder expected = new StringBuilder("[");
        StringBuilder actual = new StringBuilder("[");
        for (int i = 0; i < 150; i++) {
            expected.append(i == 0 ? "" : ",").append(i);
            actual.append(i == 0 ? "" : ",").append(i + 1);
        }
        JsonDiff.Result result = diff(expected.append("]").toString(), actual.append("]").toString());

        assertThat(result.differences()).hasSize(JsonDiff.MAX_DIFFERENCES);
        assertThat(result.truncated()).isTrue();
    }

    @Test
    void ignorePathSyntaxIsValidatedAndNormalized() {
        assertThat(IgnorePath.parse(" $[\"id\"] ").text()).isEqualTo("$.id");
        assertThat(IgnorePath.parse("$.items.*.createdAt").text()).isEqualTo("$.items[*].createdAt");
        assertThat(IgnorePath.parse("$['a.b'][0]").text()).isEqualTo("$['a.b'][0]");

        assertThatThrownBy(() -> IgnorePath.parse("id")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> IgnorePath.parse("$")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> IgnorePath.parse("$..id")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> IgnorePath.parse("$.items[?(@.a)]")).isInstanceOf(BadRequestException.class);
    }
}
