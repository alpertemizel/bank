package com.demir.testhub.variable;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Değişken motorunun birim testleri: Spring ya da veritabanı açılmaz, yalnızca sınıfların kendisi çalışır.
 * Bu yüzden milisaniyeler içinde biter; ayrıntılı durumları (JSON kaçışı, türler, kapsamlar) burada deniyoruz.
 */
class TemplateResolverTests {

    private static final long DEV = 1L;
    private static final long TEST = 2L;

    private final VariableContext context = VariableContext.start(
            Map.of("musteriNo", "1000123", "accessToken", "abc.def.ghi"),
            Map.of(DEV, new EnvironmentValues(Map.of("currency", "KGS"), Map.of("apiKey", "sk-dev-123456")),
                    TEST, new EnvironmentValues(Map.of("currency", "USD"), Map.of())),
            new RunInfo(207, 1, Instant.parse("2026-12-16T10:00:00Z")));

    private String body(String template) {
        return body(template, context, new LinkedHashSet<>());
    }

    private static String body(String template, VariableContext context, Set<String> missing) {
        return TemplateResolver.resolveBody(template, ref -> context.lookup(ref, DEV), missing);
    }

    private String text(String template, Set<String> missing) {
        return TemplateResolver.resolveText(template, ref -> context.lookup(ref, DEV), missing);
    }

    @Test
    void wholeQuotedPlaceholderTakesTheValuesType() {
        VariableContext row = context.forIteration(Map.of(
                "amount", TypedValue.number("1000.50"),
                "active", TypedValue.bool(true),
                "note", TypedValue.nullValue(),
                "currency", TypedValue.text("KGS")), 3);

        String result = body("""
                {"amount": "{{data.amount}}", "active": "{{data.active}}", "note": "{{ data.note }}",
                 "currency": "{{data.currency}}", "row": "{{run.iteration}}"}""", row, new LinkedHashSet<>());

        assertThat(result).isEqualTo("""
                {"amount": 1000.50, "active": true, "note": null,
                 "currency": "KGS", "row": 3}""");
    }

    @Test
    void textValuesAreEscapedInsideJsonStrings() {
        context.put("quote", TypedValue.text("A \"B\" \\ C\nD"));

        assertThat(body("{\"whole\": \"{{quote}}\", \"part\": \"Not: {{quote}}!\"}"))
                .isEqualTo("{\"whole\": \"A \\\"B\\\" \\\\ C\\nD\", \"part\": \"Not: A \\\"B\\\" \\\\ C\\nD!\"}");
    }

    @Test
    void unquotedPlaceholderIsWrittenAsIs() {
        // Eski yazım: tırnaksız {{x}} değerin metnini olduğu gibi yazar (kullanıcı sayı olduğunu biliyor).
        assertThat(body("{\"customerNo\": {{musteriNo}}, \"text\": \"{{musteriNo}}\"}"))
                .isEqualTo("{\"customerNo\": 1000123, \"text\": \"1000123\"}");
    }

    @Test
    void restOfTheBodyIsUntouched() {
        String template = "{\n  \"price\" : 10.50,\n  \"escaped\": \"a\\\"{{musteriNo}}\\\"b\",\n  \"list\": [1, 2]\n}";

        assertThat(body(template))
                .isEqualTo("{\n  \"price\" : 10.50,\n  \"escaped\": \"a\\\"1000123\\\"b\",\n  \"list\": [1, 2]\n}");
    }

    @Test
    void nonJsonBodyIsPlainReplacement() {
        assertThat(body("<customer id=\"{{musteriNo}}\"/>")).isEqualTo("<customer id=\"1000123\"/>");
        assertThat(body("musteriNo={{musteriNo}}&currency={{env.currency}}"))
                .isEqualTo("musteriNo=1000123&currency=KGS");
    }

    @Test
    void missingValuesStayAndAreReported() {
        Set<String> missing = new LinkedHashSet<>();

        String result = body("{\"a\": \"{{yok}}\", \"b\": \"x {{steps.login.token}}\", \"c\": \"{{env.nope}}\"}",
                context, missing);

        assertThat(result).isEqualTo("{\"a\": \"{{yok}}\", \"b\": \"x {{steps.login.token}}\", \"c\": \"{{env.nope}}\"}");
        assertThat(missing).containsExactly("yok", "steps.login.token", "env.nope");
    }

    @Test
    void environmentScopeDependsOnTheStepsEnvironment() {
        VariableRef currency = VariableRef.parse("env.currency");

        assertThat(context.lookup(currency, DEV).text()).isEqualTo("KGS");
        assertThat(context.lookup(currency, TEST).text()).isEqualTo("USD");
        assertThat(context.lookup(VariableRef.parse("secret.apiKey"), DEV).text()).isEqualTo("sk-dev-123456");
        // TEST ortamında apiKey yok: başka ortamın sırrı sızmaz.
        assertThat(context.lookup(VariableRef.parse("secret.apiKey"), TEST)).isNull();
    }

    @Test
    void stepOutputsAndRunInfo() {
        context.putStep("login", Map.of("accessToken", TypedValue.text("tok-1"), "expiresIn", TypedValue.number("3600")));

        assertThat(body("{\"t\": \"{{steps.login.accessToken}}\", \"e\": \"{{steps.login.expiresIn}}\", \"id\": \"{{run.id}}\"}"))
                .isEqualTo("{\"t\": \"tok-1\", \"e\": 3600, \"id\": 207}");
        assertThat(text("testhub-{{run.id}}-{{run.startedAt}}", new LinkedHashSet<>()))
                .isEqualTo("testhub-207-2026-12-16T10:00:00Z");
    }

    @Test
    void functionsProduceFreshValues() {
        Set<String> missing = new LinkedHashSet<>();
        String result = text("{{fn.uuid()}}|{{fn.randomInt(5, 5)}}|{{fn.randomDigits(10)}}|{{fn.randomString(8)}}|{{$uuid}}",
                missing);

        String[] parts = result.split("\\|");
        assertThat(missing).isEmpty();
        assertThat(parts[0]).matches("[0-9a-f-]{36}");
        assertThat(parts[1]).isEqualTo("5");
        assertThat(parts[2]).matches("[0-9]{10}");
        assertThat(parts[3]).matches("[A-Za-z0-9]{8}");
        assertThat(parts[4]).matches("[0-9a-f-]{36}").isNotEqualTo(parts[0]);
        // fn.randomInt sayıdır, eski $randomInt metin.
        assertThat(body("{\"n\": \"{{fn.randomInt(1, 9)}}\", \"old\": \"{{$randomInt}}\"}"))
                .matches("\\{\"n\": [1-9], \"old\": \"[0-9]+\"}");
    }

    @Test
    void iterationsAndCopiesAreIsolated() {
        VariableContext first = context.forIteration(Map.of("amount", TypedValue.number("1")), 1);
        first.put("paymentId", TypedValue.text("P-1"));
        first.putStep("pay", Map.of("paymentId", TypedValue.text("P-1")));

        VariableContext second = context.forIteration(Map.of("amount", TypedValue.number("2")), 2);

        assertThat(second.lookup(VariableRef.parse("paymentId"), DEV)).isNull();
        assertThat(second.lookup(VariableRef.parse("steps.pay.paymentId"), DEV)).isNull();
        assertThat(second.lookup(VariableRef.parse("data.amount"), DEV).text()).isEqualTo("2");
        assertThat(context.lookup(VariableRef.parse("paymentId"), DEV)).isNull();
    }

    @Test
    void secretValuesCoverSecretNamesAndAllEnvironmentSecrets() {
        context.put("refreshToken", TypedValue.text("refresh-999999"));
        context.put("paymentId", TypedValue.text("P-1"));
        context.putStep("login", Map.of("accessToken", TypedValue.text("step-token-1")));

        assertThat(context.secretValues())
                .contains("abc.def.ghi", "refresh-999999", "step-token-1", "sk-dev-123456")
                .doesNotContain("P-1", "1000123");
    }

    @Test
    void inputsWithScopesGoToTheirScope() {
        // Tek başına çalışan test: senaryodan gelecek data.x ve steps.k.v değerleri kullanıcıdan.
        VariableContext single = VariableContext.start(Map.of("data.amount", "50", "steps.login.accessToken", "t"),
                Map.of(), new RunInfo(1, 1, Instant.now()));

        assertThat(single.lookup(VariableRef.parse("data.amount"), DEV)).isEqualTo(TypedValue.text("50"));
        assertThat(single.lookup(VariableRef.parse("steps.login.accessToken"), DEV)).isEqualTo(TypedValue.text("t"));
    }

    @Test
    void referencesAreParsedWithHelpfulProblems() {
        assertThat(VariableRef.parse("steps.login.accessToken"))
                .extracting(VariableRef::kind, VariableRef::stepKey, VariableRef::name)
                .containsExactly(VariableRef.Kind.STEP, "login", "accessToken");
        assertThat(VariableRef.parse("foo.bar").problem()).contains("bilinmeyen kapsam 'foo'");
        assertThat(VariableRef.parse("steps.login").problem()).contains("{{steps.adimAnahtari.degiskenAdi}}");
        assertThat(VariableRef.parse("run.user").problem()).contains("run.id");
        assertThat(VariableRef.parse("fn.eval(1)").problem()).contains("bilinmeyen fonksiyon 'eval'");
        assertThat(VariableRef.parse("fn.randomInt(10, 1)").problem()).contains("en küçük değer");
        assertThat(VariableRef.parse("fn.randomDigits(0)").problem()).contains("1 ile 32");
        assertThat(VariableRef.parse("$nope").problem()).contains("$uuid");
        assertThat(VariableRef.parse("fn.date(-1)").valid()).isTrue();
    }

    @Test
    void placeholdersAreFoundInCanonicalForm() {
        assertThat(Placeholders.namesIn("{{ a }} {{fn.randomInt( 1 ,100 )}} {{a}} {{ merhaba dünya }} {{data.x}}"))
                .containsExactly("a", "fn.randomInt(1, 100)", "data.x");
        assertThat(Placeholders.isPlaceholderOnly("Bearer {{secret.apiKey}}")).isTrue();
        assertThat(Placeholders.isPlaceholderOnly("Bearer abc{{x}}")).isFalse();
    }

    @Test
    void jsonValuesKeepTheirTypes() {
        assertThat(TypedValue.fromJson(new java.math.BigDecimal("1E+3"), null)).isEqualTo(TypedValue.number("1000"));
        assertThat(TypedValue.fromJson(42, null).type()).isEqualTo(TypedValue.ValueType.NUMBER);
        assertThat(TypedValue.fromJson(Double.NaN, null).type()).isEqualTo(TypedValue.ValueType.TEXT);
        assertThat(TypedValue.fromJson(List.of(1, 2), "[1,2]")).isEqualTo(new TypedValue("[1,2]", TypedValue.ValueType.JSON));
        assertThat(TypedValue.isJsonNumber("007")).isFalse();
        assertThat(TypedValue.isJsonNumber("10,50")).isFalse();
    }
}
