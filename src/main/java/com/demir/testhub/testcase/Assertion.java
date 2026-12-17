package com.demir.testhub.testcase;

/**
 * Bir doğrulama (assertion): "yanıtta şu olmalı" kuralı. Ör.:
 * - {type: STATUS, operator: EQUALS, expected: "200"}
 * - {type: JSON_PATH, target: "$.status", operator: EQUALS, expected: "COMPLETED"}
 * - {type: RESPONSE_TIME, operator: LESS_THAN, expected: "2000"}
 * - {type: JSON_PATH, target: "$.balance", operator: EQUALS,
 *    expected: "{{steps.once.bakiye}} - {{data.tutar}}", formula: true}
 *
 * @param target   HEADER için başlık adı, JSON_PATH için JSONPath ifadesi; diğerlerinde null
 * @param expected beklenen değer; EXISTS / NOT_EXISTS için null. {{degisken}} içerebilir.
 * @param formula  true: expected bir formül (bkz. expression.Expression); beklenen değer çalıştırırken hesaplanır.
 *                 Yalnızca =, ≠, <, > karşılaştırmalarında. Eski kayıtlarda alan yok → false.
 */
public record Assertion(AssertionType type, String target, AssertionOperator operator, String expected,
                        Boolean formula) {

    // "Compact constructor": record'un alanlarına atanmadan önce çalışır. JSON'da formula yoksa (eski kayıtlar,
    // formül kullanmayan istemciler) null gelir; false'a çevrilir, böylece formula() hiç null dönmez.
    public Assertion {
        formula = Boolean.TRUE.equals(formula);
    }
}
