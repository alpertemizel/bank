package com.demir.testhub.expression;

/**
 * Formül yazılamadı (sözdizimi hatası) ya da hesaplanamadı (sayı değil, sıfıra bölme, tanımsız değişken...).
 * Mesaj Türkçe ve kullanıcıya olduğu gibi gösterilir; sözdizimi hatalarında kaçıncı karakterde olduğunu da söyler.
 *
 * RuntimeException: Java'da "denetlenmeyen" (unchecked) hata. Her metot imzasına "throws" yazmak gerekmez;
 * yakalaması gereken yer (kaydederken AssertionRules, çalıştırırken TestRunner) yakalar.
 */
public class ExpressionException extends RuntimeException {

    // Integer (int değil): yeri olmayan hatalarda (formül boş, sıfıra bölme) null.
    private final Integer position;

    public ExpressionException(String message) {
        this(message, null);
    }

    private ExpressionException(String message, Integer position) {
        super(message);
        this.position = position;
    }

    /** @param position hatanın formüldeki yeri, 0'dan sayılır; mesajda 1'den sayılarak gösterilir */
    static ExpressionException at(int position, String message) {
        return new ExpressionException((position + 1) + ". karakterde: " + message, position);
    }

    /** Hatanın formüldeki yeri (0'dan); belli bir yeri yoksa null. Ekran imleci/işareti buraya koyar. */
    public Integer position() {
        return position;
    }
}
