package com.demir.testhub.expression;

import com.demir.testhub.variable.EnvironmentValues;
import com.demir.testhub.variable.RunInfo;
import com.demir.testhub.variable.TypedValue;
import com.demir.testhub.variable.VariableContext;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Formül motorunun birim testleri: Spring ve veritabanı açılmaz, milisaniyeler içinde biter.
 */
class ExpressionTests {

    private static final long DEV = 1L;

    // Çalıştırırken girilen değişkenler hep metin ("150"); veri seti ve yanıttan çekilenler türlü (sayı 1000.00).
    private final VariableContext context = VariableContext.start(
            Map.of("tutar", "150", "tip", "EFT", "aktif", "true", "hesapNo", "00123", "kod", "1) || (1"),
            Map.of(DEV, new EnvironmentValues(Map.of("komisyonOrani", "0.015"), Map.of())),
            new RunInfo(7, 1, Instant.parse("2026-12-17T10:00:00Z")));

    private String eval(String formula) {
        return Expression.parse(formula).evaluate(ref -> context.lookup(ref, DEV)).text();
    }

    private String evalRow(String formula, Map<String, TypedValue> row) {
        VariableContext iteration = context.forIteration(row, 1);
        return Expression.parse(formula).evaluate(ref -> iteration.lookup(ref, DEV)).text();
    }

    @Test
    void decimalArithmeticIsExact() {
        // double ile 0.30000000000000004 olurdu.
        assertThat(eval("0.1 + 0.2")).isEqualTo("0.3");
        assertThat(eval("0.1 + 0.2 == 0.3")).isEqualTo("true");
        assertThat(eval("1000.00 - 150 - 0.50")).isEqualTo("849.50");
    }

    // Mimari belgedeki örnek: ödeme sonrası bakiye = önceki bakiye − tutar − masraf.
    @Test
    void balanceAfterPaymentFromStepsAndDataset() {
        context.putStep("once", Map.of("bakiye", TypedValue.number("1000.00")));

        String result = evalRow("{{steps.once.bakiye}} - {{data.tutar}} - {{data.masraf}}",
                Map.of("tutar", TypedValue.number("150"), "masraf", TypedValue.text("0.50")));

        assertThat(result).isEqualTo("849.50");
    }

    @Test
    void textVariablesThatLookLikeNumbersAreUsedAsNumbers() {
        assertThat(eval("{{tutar}} * 2")).isEqualTo("300");
        assertThat(eval("{{tutar}} * {{env.komisyonOrani}}")).isEqualTo("2.250");
        assertThat(eval("{{tutar}} > 100")).isEqualTo("true");
    }

    @Test
    void operatorPrecedenceAndParentheses() {
        assertThat(eval("2 + 3 * 4")).isEqualTo("14");
        assertThat(eval("(2 + 3) * 4")).isEqualTo("20");
        assertThat(eval("10 - 2 - 3")).isEqualTo("5"); // soldan sağa: (10 - 2) - 3
        assertThat(eval("-2 * 3")).isEqualTo("-6");
        assertThat(eval("- -2")).isEqualTo("2");
        assertThat(eval("10 % 3")).isEqualTo("1");
        assertThat(eval("1 + 2 == 3 && 2 * 2 == 4 || false")).isEqualTo("true");
    }

    @Test
    void divisionAndRounding() {
        assertThat(eval("10 / 4")).isEqualTo("2.5");
        assertThat(eval("6 / 2")).isEqualTo("3");
        assertThat(eval("round(10 / 3, 2)")).isEqualTo("3.33");
        assertThat(eval("round(2.345, 2)")).isEqualTo("2.35");
        assertThat(eval("round(-2.345, 2)")).isEqualTo("-2.35");
        assertThat(eval("round(2.5)")).isEqualTo("3");
        assertThat(eval("abs(-5.5) + min(3, 1, 2) + max(1, 4)")).isEqualTo("10.5");
        assertThatThrownBy(() -> eval("1 / (2 - 2)")).hasMessage("Sıfıra bölme");
        assertThatThrownBy(() -> eval("round(1.5, 1.5)")).hasMessageContaining("tamsayı");
    }

    @Test
    void equalityFollowsAssertionRules() {
        assertThat(eval("10 == 10.00")).isEqualTo("true");
        assertThat(eval("{{tip}} == 'EFT'")).isEqualTo("true");
        assertThat(eval("{{tip}} != \"HAVALE\"")).isEqualTo("true");
        assertThat(eval("{{aktif}} == true")).isEqualTo("true");
        // Başında sıfır olan değer kimliktir (hesap no), sayı değil: 00123 ≠ 123
        assertThat(eval("{{hesapNo}} == 123")).isEqualTo("false");
        assertThat(eval("{{hesapNo}} == '00123'")).isEqualTo("true");
        assertThat(eval("null == null")).isEqualTo("true");
        assertThat(eval("{{tip}} == null")).isEqualTo("false");
    }

    @Test
    void logicalOperatorsShortCircuit() {
        // Sağ taraf hiç hesaplanmaz; tanımsız değişken hata vermez.
        assertThat(eval("false && {{yok}} > 1")).isEqualTo("false");
        assertThat(eval("true || {{yok}} > 1")).isEqualTo("true");
        assertThat(eval("!({{tutar}} > 1000)")).isEqualTo("true");
        assertThat(eval("{{aktif}} && {{tip}} == 'EFT'")).isEqualTo("true");
    }

    // Değişkenin değeri formüle metin olarak yapıştırılmaz: "1) || (1" bir değerdir, kod değil.
    @Test
    void variableValueIsNeverParsedAsCode() {
        assertThat(eval("{{kod}} == 1")).isEqualTo("false");
        assertThatThrownBy(() -> eval("{{kod}} + 1")).hasMessageContaining("sayı olmalı");
    }

    @Test
    void evaluationErrorsExplainTheProblem() {
        assertThatThrownBy(() -> eval("{{yok}} + 1")).hasMessage("Tanımsız değişken: {{yok}}");
        assertThatThrownBy(() -> eval("{{tip}} * 2")).hasMessageContaining("sayı olmalı, değer: 'EFT'");
        assertThatThrownBy(() -> eval("{{tutar}} && true")).hasMessageContaining("true ya da false");
        assertThatThrownBy(() -> eval("'a' < 'b'")).hasMessageContaining("sayı olmalı");
    }

    @Test
    void syntaxErrorsPointAtThePositionWithAHint() {
        assertThatThrownBy(() -> Expression.parse("{{tutar}} = 5")).hasMessage("11. karakterde: eşitlik için == yazın");
        assertThatThrownBy(() -> Expression.parse("tutar - 1")).hasMessageContaining("{{tutar}} biçiminde");
        assertThatThrownBy(() -> Expression.parse("data.tutar - 1")).hasMessageContaining("{{data.tutar}} biçiminde");
        assertThatThrownBy(() -> Expression.parse("$.balance - 1")).hasMessageContaining("Değişken çekme");
        assertThatThrownBy(() -> Expression.parse("2 +")).hasMessageContaining("eksik bitti");
        assertThatThrownBy(() -> Expression.parse("(2 + 3")).hasMessageContaining("kapanmayan parantez");
        assertThatThrownBy(() -> Expression.parse("2 3")).hasMessageContaining("işlem");
        assertThatThrownBy(() -> Expression.parse("0,50")).hasMessageContaining("nokta");
        assertThatThrownBy(() -> Expression.parse("1 < 2 < 3")).hasMessageContaining("zincirlenemez");
        assertThatThrownBy(() -> Expression.parse("'EFT")).hasMessageContaining("kapanmayan tırnak");
        assertThatThrownBy(() -> Expression.parse("'{{tip}}' == 'EFT'")).hasMessageContaining("tırnak içinde değişken");
        assertThatThrownBy(() -> Expression.parse("1 and 2")).hasMessageContaining("&&");
        assertThatThrownBy(() -> Expression.parse("exec(1)")).hasMessageContaining("bilinmeyen fonksiyon 'exec'");
        assertThatThrownBy(() -> Expression.parse("round(1, 2, 3)")).hasMessageContaining("1 ya da 2 argüman");
        assertThatThrownBy(() -> Expression.parse("{{foo.bar}} + 1")).hasMessageContaining("bilinmeyen kapsam");
        assertThatThrownBy(() -> Expression.parse("  ")).hasMessage("Formül boş");
    }

    // Kötü niyetli ya da hatalı girdiler sunucuyu yormamalı.
    @Test
    void limitsProtectTheServer() {
        assertThatThrownBy(() -> Expression.parse("(".repeat(60) + "1" + ")".repeat(60)))
                .hasMessageContaining("çok iç içe");
        assertThatThrownBy(() -> Expression.parse("1+".repeat(600) + "1"))
                .hasMessageContaining("en fazla 1000 karakter");
        // JSON'da 1e999999999 yazılabilir; toplamaya çalışmak milyarlarca basamak demek. Hemen reddedilir.
        context.put("dev", TypedValue.number("1e999999999"));
        assertThatThrownBy(() -> eval("{{dev}} + 0.01")).hasMessageContaining("büyüklüğü aşıyor");
        assertThatThrownBy(() -> eval("9".repeat(30) + " * " + "9".repeat(30)))
                .hasMessageContaining("büyüklüğü aşıyor");
    }

    @Test
    void resultKeepsItsType() {
        Expression formula = Expression.parse("{{tutar}} - 0.50");
        TypedValue value = formula.evaluate(ref -> context.lookup(ref, DEV));
        assertThat(value.type()).isEqualTo(TypedValue.ValueType.NUMBER);
        assertThat(Expression.parse("'EFT'").evaluate(ref -> null).type()).isEqualTo(TypedValue.ValueType.TEXT);
        assertThat(Expression.parse("1 < 2").evaluate(ref -> null).type()).isEqualTo(TypedValue.ValueType.BOOLEAN);
    }
}
