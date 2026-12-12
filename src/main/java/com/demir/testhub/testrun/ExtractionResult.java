package com.demir.testhub.testrun;

import com.demir.testhub.testcase.ExtractionSource;

/**
 * Yanıttan değişken çekmenin sonucu.
 *
 * @param value   çekilen değer (maskeli; adı token/şifre gibi görünen değişkenlerde tamamen "****")
 * @param message başarısızlık nedeni; başarılıysa null
 */
public record ExtractionResult(String variable, ExtractionSource source, String expression, boolean passed,
                               String value, String message) {
}
