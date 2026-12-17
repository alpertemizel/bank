package com.demir.testhub.testrun;

import com.demir.testhub.testcase.AssertionOperator;
import com.demir.testhub.testcase.AssertionType;

/**
 * Bir doğrulamanın sonucu.
 *
 * @param expected    değişkenleri doldurulmuş beklenen değer (maskeli). Formülde hesaplanan sonuç ("849.50");
 *                    formül hesaplanamadıysa null.
 * @param calculation yalnızca formülde: değişkenlerin yerine değerleri yazılmış formül (maskeli), ör.
 *                    "1000.00 - 150 - 0.50". Sonucun nereden geldiği görünsün diye. Formül değilse null.
 * @param actual      yanıtta bulunan değer (maskeli, uzunsa kısaltılmış); bulunamadıysa null
 * @param message     başarısızlık nedeni ("Alan bulunamadı", "Sayı değil"...); geçtiyse null
 */
public record AssertionResult(AssertionType type, String target, AssertionOperator operator, String expected,
                              String calculation, boolean passed, String actual, String message) {
}
