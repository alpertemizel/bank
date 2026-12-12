package com.demir.testhub.testrun;

import com.demir.testhub.testcase.Assertion;
import com.demir.testhub.testcase.AssertionOperator;
import com.demir.testhub.testrun.ResponseInspector.Actual;

import java.math.BigDecimal;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Tek bir doğrulamayı yanıta uygular: gerçek değeri okur, beklenenle karşılaştırır.
 *
 * Karşılaştırma kuralları:
 * - EQUALS: iki taraf da sayıysa sayı olarak (10 = 10.0 = 10.00), değilse metin olarak (büyük/küçük harf duyarlı).
 *   Başında sıfır olan değerler ("00123") sayı sayılmaz, metin olarak karşılaştırılır.
 * - LESS_THAN / GREATER_THAN: iki taraf da sayı olmalı.
 * - MATCHES: regex metnin herhangi bir yerinde eşleşmeli; tamamı için ^...$ kullanılır.
 */
final class AssertionEvaluator {

    private static final Pattern LEADING_ZERO = Pattern.compile("-?0\\d");

    private AssertionEvaluator() {
    }

    /** Doğrulamanın sonucu: geçti mi, gerçek değer ve (başarısızsa) neden. */
    record Outcome(boolean passed, String actual, String message) {

        static Outcome pass(String actual) {
            return new Outcome(true, actual, null);
        }

        static Outcome fail(String actual, String message) {
            return new Outcome(false, actual, message);
        }
    }

    /**
     * @param expected değişkenleri doldurulmuş beklenen değer (EXISTS/NOT_EXISTS'te null)
     */
    static Outcome evaluate(Assertion assertion, String expected, ResponseInspector inspector) {
        Actual actual = switch (assertion.type()) {
            case STATUS -> inspector.status();
            case RESPONSE_TIME -> inspector.responseTime();
            case HEADER -> inspector.header(assertion.target());
            case JSON_PATH -> inspector.jsonPath(assertion.target());
            case BODY -> inspector.body();
        };
        if (actual.problem() != null) {
            return Outcome.fail(null, actual.problem());
        }

        AssertionOperator op = assertion.operator();
        if (op == AssertionOperator.EXISTS) {
            return actual.present() ? Outcome.pass(actual.value()) : Outcome.fail(null, "Bulunamadı");
        }
        if (op == AssertionOperator.NOT_EXISTS) {
            return actual.present() ? Outcome.fail(actual.value(), "Olmaması gerekiyordu") : Outcome.pass(null);
        }
        if (!actual.present()) {
            return Outcome.fail(null, "Bulunamadı");
        }

        String value = actual.value();
        return switch (op) {
            case EQUALS -> check(sameValue(value, expected), value, "Eşit değil");
            case NOT_EQUALS -> check(!sameValue(value, expected), value, "Eşit olmaması gerekiyordu");
            case CONTAINS -> check(value.contains(expected), value, "İçermiyor");
            case NOT_CONTAINS -> check(!value.contains(expected), value, "İçermemesi gerekiyordu");
            case LESS_THAN, GREATER_THAN -> compareNumbers(op, value, expected);
            case MATCHES -> matches(value, expected);
            case EXISTS, NOT_EXISTS -> throw new IllegalStateException("yukarıda ele alındı");
        };
    }

    private static Outcome check(boolean ok, String actual, String failMessage) {
        return ok ? Outcome.pass(actual) : Outcome.fail(actual, failMessage);
    }

    private static boolean sameValue(String actual, String expected) {
        BigDecimal a = number(actual);
        BigDecimal e = number(expected);
        if (a != null && e != null) {
            // compareTo: 10.0 ile 10.00'ı eşit sayar (equals saymazdı, ölçekleri farklı).
            return a.compareTo(e) == 0;
        }
        return actual.equals(expected);
    }

    private static Outcome compareNumbers(AssertionOperator op, String actual, String expected) {
        BigDecimal a = number(actual);
        BigDecimal e = number(expected);
        if (a == null) {
            return Outcome.fail(actual, "Gerçek değer sayı değil");
        }
        if (e == null) {
            return Outcome.fail(actual, "Beklenen değer sayı değil: " + expected);
        }
        int cmp = a.compareTo(e);
        boolean ok = op == AssertionOperator.LESS_THAN ? cmp < 0 : cmp > 0;
        return check(ok, actual, op == AssertionOperator.LESS_THAN ? "Küçük değil" : "Büyük değil");
    }

    private static Outcome matches(String actual, String regex) {
        try {
            return check(Pattern.compile(regex).matcher(actual).find(), actual, "Desenle eşleşmiyor");
        } catch (PatternSyntaxException e) {
            // Beklenen değer değişkenden geldiyse kayıtta denetlenemedi; geçersiz regex burada yakalanır.
            return Outcome.fail(actual, "Geçersiz düzenli ifade: " + regex);
        }
    }

    private static BigDecimal number(String value) {
        // Başında sıfır olan değerler ("00123" hesap no gibi) kimliktir, sayı değil: "00123" ≠ "123".
        if (value == null || LEADING_ZERO.matcher(value.trim()).lookingAt()) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
