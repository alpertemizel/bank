package com.demir.testhub.expression;

/**
 * Formül yazılamadı (sözdizimi hatası) ya da hesaplanamadı (sayı değil, sıfıra bölme, tanımsız değişken...).
 * Mesaj Türkçe ve kullanıcıya olduğu gibi gösterilir; sözdizimi hatalarında kaçıncı karakterde olduğunu da söyler.
 *
 * RuntimeException: Java'da "denetlenmeyen" (unchecked) hata. Her metot imzasına "throws" yazmak gerekmez;
 * yakalaması gereken yer (kaydederken AssertionRules, çalıştırırken TestRunner) yakalar.
 */
public class ExpressionException extends RuntimeException {

    public ExpressionException(String message) {
        super(message);
    }

    /** @param position hatanın formüldeki yeri, 0'dan sayılır; mesajda 1'den sayılarak gösterilir */
    static ExpressionException at(int position, String message) {
        return new ExpressionException((position + 1) + ". karakterde: " + message);
    }
}
