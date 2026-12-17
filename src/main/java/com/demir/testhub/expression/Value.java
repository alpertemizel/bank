package com.demir.testhub.expression;

import com.demir.testhub.variable.TypedValue;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * Formül hesaplanırken ara değerler: sayı, metin, doğru/yanlış ya da null.
 *
 * "sealed interface": bu arayüzü YALNIZCA aşağıda sayılan tipler uygulayabilir. Faydası: switch ile bir Value'nun
 * türüne bakarken derleyici tüm durumları ele alıp almadığımızı denetler; yeni bir tür eklenirse unutulan her
 * switch derleme hatası verir.
 *
 * Sayılar her zaman BigDecimal: double ile 0.1 + 0.2 = 0.30000000000000004 olur, para hesabında kuruş kayar.
 * BigDecimal ondalık sayıyı tam tutar: 0.1 + 0.2 = 0.3.
 */
sealed interface Value {

    record Num(BigDecimal value) implements Value {
    }

    record Text(String value) implements Value {
    }

    record Bool(boolean value) implements Value {
    }

    /** null: enum'un tek değeri; "değer yok" anlamında her yerde aynı nesne kullanılır. */
    enum Null implements Value {
        INSTANCE
    }

    // Metin olarak gelen sayı: "150", "-0.50", "00123". Değişkenler (çalıştırırken girilen, ortam değişkeni,
    // başlıktan çekilen) hep metindir; hesapta kullanılabilmeleri için sayıya çevrilirler.
    Pattern NUMBER_TEXT = Pattern.compile("-?\\d+(\\.\\d+)?");

    /**
     * Sayının en fazla kaç tam ve kaç ondalık basamağı olabilir. Neden sınır? JSON'da 1e999999999 yazmak serbest;
     * böyle bir sayıyla 0.01'i toplamak milyarlarca basamaklık bir sonuç üretmeye çalışır ve sunucuyu kilitler
     * (DoS: hizmet dışı bırakma). Bankacılıktaki tutarlar bu sınırın çok altında kalır.
     */
    int MAX_DIGITS = 40;

    static Value of(TypedValue typed) {
        return switch (typed.type()) {
            case NUMBER -> new Num(checked(new BigDecimal(typed.text())));
            case BOOLEAN -> new Bool(Boolean.parseBoolean(typed.text()));
            case NULL -> Null.INSTANCE;
            // Nesne ve diziler JSON metni olarak: eşitlikte karşılaştırılabilir, hesapta kullanılamaz.
            case TEXT, JSON -> new Text(typed.text());
        };
    }

    /** Sayı basamak sınırını aşıyorsa hata (bkz. MAX_DIGITS). Her ara sonuçta da çağrılır. */
    static BigDecimal checked(BigDecimal number) {
        // precision: toplam anlamlı basamak; scale: ondalık basamak. 1234.56 → precision 6, scale 2, tam kısım 4.
        // 1E+5 gibi sayılarda scale eksi olur (-5): tam kısım = 1 - (-5) = 6 basamak.
        int integerDigits = number.precision() - number.scale();
        if (integerDigits > MAX_DIGITS || number.scale() > MAX_DIGITS) {
            throw new ExpressionException("Sayı izin verilen büyüklüğü aşıyor (en fazla " + MAX_DIGITS
                    + " tam ve " + MAX_DIGITS + " ondalık basamak)");
        }
        return number;
    }

    /** Değerin metin hali: sayı "849.50", doğru/yanlış "true", null "null". */
    static String text(Value value) {
        return switch (value) {
            case Num n -> n.value().toPlainString();
            case Text t -> t.value();
            case Bool b -> String.valueOf(b.value());
            case Null n -> "null";
        };
    }

    /** Hesap sonucu, değişken sisteminin türlü değerine (TypedValue) dönüştürülür. */
    static TypedValue toTyped(Value value) {
        return switch (value) {
            case Num n -> TypedValue.number(n.value().toPlainString());
            case Text t -> TypedValue.text(t.value());
            case Bool b -> TypedValue.bool(b.value());
            case Null n -> TypedValue.nullValue();
        };
    }

    /**
     * Hesapta (+ - * / < >) kullanılacak sayı. Metin "150" gibi sayı biçimindeyse sayıya çevrilir;
     * değilse hata. "00123" de 123 olur: hesap yapılıyorsa kullanıcı onu sayı olarak kastetmiştir.
     */
    static BigDecimal number(Value value, String what) {
        return switch (value) {
            case Num n -> n.value();
            case Text t when NUMBER_TEXT.matcher(t.value().trim()).matches() ->
                    checked(new BigDecimal(t.value().trim()));
            default -> throw new ExpressionException(what + " sayı olmalı, değer: " + describe(value));
        };
    }

    /** && || ! için doğru/yanlış. Metin "true"/"false" da kabul edilir (değişkenler metin gelir). */
    static boolean bool(Value value, String what) {
        return switch (value) {
            case Bool b -> b.value();
            case Text t when t.value().equals("true") -> true;
            case Text t when t.value().equals("false") -> false;
            default -> throw new ExpressionException(what + " true ya da false olmalı, değer: " + describe(value));
        };
    }

    /**
     * Eşitlik (== ve !=). Doğrulamalardaki "=" ile aynı kural (bkz. AssertionEvaluator):
     * - iki taraf da sayıysa sayı olarak: 10 == 10.0 == 10.00
     * - başında sıfır olan metin ("00123", hesap no gibi) sayı sayılmaz: '00123' == 123 yanlış
     * - null yalnızca null'a eşit
     * - diğerleri metin halleriyle: true == 'true' doğru
     */
    static boolean same(Value left, Value right) {
        if (left instanceof Null || right instanceof Null) {
            return left instanceof Null && right instanceof Null;
        }
        BigDecimal a = strictNumber(left);
        BigDecimal b = strictNumber(right);
        if (a != null && b != null) {
            // compareTo: ölçeği farklı ama değeri aynı sayıları eşit sayar (equals saymazdı: 10.0 ≠ 10.00).
            return a.compareTo(b) == 0;
        }
        return text(left).equals(text(right));
    }

    private static BigDecimal strictNumber(Value value) {
        return switch (value) {
            case Num n -> n.value();
            case Text t when TypedValue.isJsonNumber(t.value()) -> checked(new BigDecimal(t.value()));
            default -> null;
        };
    }

    /**
     * Hata mesajı için gösterim: metin tırnaklı. Burada KISALTILMAZ: değer bir token olabilir ve çağıran mesajı
     * maskeler (SecretMasker). Yarıda kesilmiş bir token maskeleyicinin aradığı metne uymaz, ilk kısmı açıkta
     * kalırdı. Kısaltma maskelemeden SONRA yapılır (TestRunner).
     */
    static String describe(Value value) {
        return value instanceof Text ? "'" + text(value) + "'" : text(value);
    }
}
