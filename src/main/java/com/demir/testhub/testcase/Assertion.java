package com.demir.testhub.testcase;

/**
 * Bir doğrulama (assertion): "yanıtta şu olmalı" kuralı. Ör.:
 * - {type: STATUS, operator: EQUALS, expected: "200"}
 * - {type: JSON_PATH, target: "$.status", operator: EQUALS, expected: "COMPLETED"}
 * - {type: RESPONSE_TIME, operator: LESS_THAN, expected: "2000"}
 *
 * @param target   HEADER için başlık adı, JSON_PATH için JSONPath ifadesi; diğerlerinde null
 * @param expected beklenen değer; EXISTS / NOT_EXISTS için null. {{degisken}} içerebilir.
 */
public record Assertion(AssertionType type, String target, AssertionOperator operator, String expected) {
}
