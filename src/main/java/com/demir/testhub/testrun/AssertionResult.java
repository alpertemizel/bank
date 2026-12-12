package com.demir.testhub.testrun;

import com.demir.testhub.testcase.AssertionOperator;
import com.demir.testhub.testcase.AssertionType;

/**
 * Bir doğrulamanın sonucu.
 *
 * @param expected değişkenleri doldurulmuş beklenen değer (maskeli)
 * @param actual   yanıtta bulunan değer (maskeli, uzunsa kısaltılmış); bulunamadıysa null
 * @param message  başarısızlık nedeni ("Alan bulunamadı", "Sayı değil"...); geçtiyse null
 */
public record AssertionResult(AssertionType type, String target, AssertionOperator operator, String expected,
                              boolean passed, String actual, String message) {
}
