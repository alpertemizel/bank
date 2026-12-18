package com.demir.testhub.testcase;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.expression.Expression;
import com.demir.testhub.expression.ExpressionException;
import com.jayway.jsonpath.InvalidPathException;
import com.jayway.jsonpath.JsonPath;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static com.demir.testhub.testcase.AssertionOperator.CONTAINS;
import static com.demir.testhub.testcase.AssertionOperator.EQUALS;
import static com.demir.testhub.testcase.AssertionOperator.EXISTS;
import static com.demir.testhub.testcase.AssertionOperator.GREATER_THAN;
import static com.demir.testhub.testcase.AssertionOperator.LESS_THAN;
import static com.demir.testhub.testcase.AssertionOperator.MATCHES;
import static com.demir.testhub.testcase.AssertionOperator.NOT_CONTAINS;
import static com.demir.testhub.testcase.AssertionOperator.NOT_EQUALS;
import static com.demir.testhub.testcase.AssertionOperator.NOT_EXISTS;

/**
 * Doğrulama ve değişken çekme kurallarının kayıt anındaki kontrolü. Hatalı kural kaydedilmesin,
 * test çalışırken değil kaydederken fark edilsin (ör. bozuk JSONPath ifadesi).
 */
final class AssertionRules {

    static final int MAX_ASSERTIONS = 50;
    static final int MAX_EXTRACTIONS = 20;

    // Her türde anlamlı olan karşılaştırmalar. Ör. durum kodu "içerir" ile denetlenmez.
    private static final Set<AssertionOperator> NUMERIC = EnumSet.of(EQUALS, NOT_EQUALS, LESS_THAN, GREATER_THAN);
    private static final Set<AssertionOperator> TEXT =
            EnumSet.of(EQUALS, NOT_EQUALS, CONTAINS, NOT_CONTAINS, EXISTS, NOT_EXISTS, MATCHES);
    // Beklenen değeri formülle hesaplanabilen karşılaştırmalar.
    private static final Set<AssertionOperator> FORMULA = EnumSet.of(EQUALS, NOT_EQUALS, LESS_THAN, GREATER_THAN);

    private AssertionRules() {
    }

    static List<Assertion> normalizeAssertions(List<Assertion> assertions) {
        List<Assertion> list = assertions == null ? List.of() : assertions;
        if (list.size() > MAX_ASSERTIONS) {
            throw new BadRequestException("En fazla " + MAX_ASSERTIONS + " doğrulama olabilir");
        }
        List<Assertion> result = new ArrayList<>();
        for (Assertion assertion : list) {
            result.add(normalize(assertion));
        }
        return result;
    }

    private static Assertion normalize(Assertion a) {
        if (a == null || a.type() == null || a.operator() == null) {
            throw new BadRequestException("Doğrulamanın türü ve karşılaştırması seçilmeli");
        }
        AssertionOperator op = a.operator();
        Set<AssertionOperator> allowed = switch (a.type()) {
            case STATUS -> NUMERIC;
            case RESPONSE_TIME -> EnumSet.of(LESS_THAN);
            case HEADER, JSON_PATH -> EnumSet.allOf(AssertionOperator.class);
            case BODY -> EnumSet.of(CONTAINS, NOT_CONTAINS, MATCHES);
        };
        if (!allowed.contains(op)) {
            throw new BadRequestException(a.type() + " doğrulamasında " + op + " kullanılamaz");
        }

        String target = trimToNull(a.target());
        switch (a.type()) {
            case HEADER -> {
                if (target == null) {
                    throw new BadRequestException("Başlık doğrulamasında başlık adı zorunlu");
                }
            }
            case JSON_PATH -> checkJsonPath(target);
            default -> target = null; // diğer türlerde hedef kullanılmıyor
        }

        if (a.formula()) {
            return new Assertion(a.type(), target, op, checkFormula(op, a.expected()), true);
        }

        boolean needsExpected = op != EXISTS && op != NOT_EXISTS;
        String expected = needsExpected ? a.expected() : null;
        if (needsExpected) {
            if (expected == null || expected.isEmpty()) {
                throw new BadRequestException("Doğrulamada beklenen değer zorunlu (" + a.type() + " " + op + ")");
            }
            if (expected.length() > 10_000) {
                throw new BadRequestException("Beklenen değer en fazla 10.000 karakter olabilir");
            }
            // Değişken içeriyorsa ({{amount}}) gerçek değer çalıştırınca belli olur; şimdi denetlenemez.
            boolean hasVariable = !Variables.namesIn(expected).isEmpty();
            if (!hasVariable) {
                checkExpected(a.type(), op, expected);
            }
        }
        return new Assertion(a.type(), target, op, expected, false);
    }

    /**
     * Formüllü beklenen değer: yalnızca sayı/eşitlik karşılaştırmalarında anlamlı ("içerir" ya da regex'in
     * beklenen değerini hesaplamak gerekmez). Formülün yazımı şimdi denetlenir; değeri çalıştırınca hesaplanır.
     */
    private static String checkFormula(AssertionOperator op, String formula) {
        if (!FORMULA.contains(op)) {
            throw new BadRequestException("Formül yalnızca =, ≠, < ve > karşılaştırmalarında kullanılabilir");
        }
        if (formula == null || formula.isBlank()) {
            throw new BadRequestException("Formül boş olamaz");
        }
        try {
            Expression.parse(formula);
        } catch (ExpressionException e) {
            throw new BadRequestException("Formül hatası: " + e.getMessage());
        }
        return formula.strip();
    }

    private static void checkExpected(AssertionType type, AssertionOperator op, String expected) {
        if (type == AssertionType.STATUS) {
            int status = parseLong(expected, "Durum kodu sayı olmalı").intValue();
            if (status < 100 || status > 599) {
                throw new BadRequestException("Durum kodu 100–599 arasında olmalı");
            }
        }
        if (type == AssertionType.RESPONSE_TIME && parseLong(expected, "Yanıt süresi milisaniye olarak sayı olmalı") <= 0) {
            throw new BadRequestException("Yanıt süresi sınırı 0'dan büyük olmalı");
        }
        if ((op == LESS_THAN || op == GREATER_THAN) && !isNumber(expected)) {
            throw new BadRequestException(op + " için beklenen değer sayı olmalı: " + expected);
        }
        if (op == MATCHES) {
            try {
                Pattern.compile(expected);
            } catch (PatternSyntaxException e) {
                throw new BadRequestException("Geçersiz düzenli ifade (regex): " + expected);
            }
        }
    }

    static List<Extraction> normalizeExtractions(List<Extraction> extractions) {
        List<Extraction> list = extractions == null ? List.of() : extractions;
        if (list.size() > MAX_EXTRACTIONS) {
            throw new BadRequestException("En fazla " + MAX_EXTRACTIONS + " değişken çekilebilir");
        }
        Set<String> names = new HashSet<>();
        List<Extraction> result = new ArrayList<>();
        for (Extraction e : list) {
            if (e == null || e.source() == null) {
                throw new BadRequestException("Değişkenin kaynağı seçilmeli");
            }
            String variable = trimToNull(e.variable());
            if (variable == null || !Variables.NAME.matcher(variable).matches()) {
                throw new BadRequestException("Geçersiz değişken adı: '" + e.variable()
                        + "' (harf veya _ ile başlamalı; harf, rakam ve _ içerebilir)");
            }
            if (!names.add(variable)) {
                throw new BadRequestException("Aynı değişken iki kez çekilemez: " + variable);
            }
            String expression = trimToNull(e.expression());
            if (e.source() == ExtractionSource.JSON_PATH) {
                checkJsonPath(expression);
            } else if (expression == null) {
                throw new BadRequestException("Değişkenin okunacağı başlık adı zorunlu: " + variable);
            }
            result.add(new Extraction(variable, e.source(), expression, e.allowsMissing() ? Boolean.TRUE : null));
        }
        return result;
    }

    /** JSONPath ifadesini derlemeyi dener; sözdizimi hatalıysa 400. */
    private static void checkJsonPath(String path) {
        if (path == null) {
            throw new BadRequestException("JSONPath ifadesi zorunlu (ör. $.data.id)");
        }
        try {
            JsonPath.compile(path);
        } catch (InvalidPathException | IllegalArgumentException e) {
            throw new BadRequestException("Geçersiz JSONPath ifadesi: " + path);
        }
    }

    private static Long parseLong(String value, String message) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new BadRequestException(message + ": " + value);
        }
    }

    static boolean isNumber(String value) {
        try {
            new java.math.BigDecimal(value.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
