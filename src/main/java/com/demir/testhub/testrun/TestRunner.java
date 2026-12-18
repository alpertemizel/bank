package com.demir.testhub.testrun;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.execution.ExchangeView;
import com.demir.testhub.execution.Execution;
import com.demir.testhub.limits.RunLimiter;
import com.demir.testhub.execution.RequestSpec;
import com.demir.testhub.execution.SecretMasker;
import com.demir.testhub.expression.Expression;
import com.demir.testhub.expression.ExpressionException;
import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.QueryParam;
import com.demir.testhub.regression.RegressionResult;
import com.demir.testhub.regression.RegressionService;
import com.demir.testhub.testcase.Assertion;
import com.demir.testhub.testcase.Extraction;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.testrun.ResponseInspector.Actual;
import com.demir.testhub.variable.TemplateResolver;
import com.demir.testhub.variable.TypedValue;
import com.demir.testhub.variable.VariableContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Test motoru: bir test case'i bir ortamda çalıştırır.
 *
 * 1. {{...}} yerlerini doldur (kapsamlar: VariableRef; doldurma: TemplateResolver). Tanımsız değişken varsa
 *    istek gönderilmez, test başarısız.
 * 2. İsteği gönder (RequestExecutor: SSRF, kimlik bilgisi, süre/boyut sınırları). Testte açıksa geçici hatada
 *    yeniden dener (RequestAttempts, RetryPolicy). Veriyi değiştiren istek yanıtsız kalırsa sonuç BELİRSİZ'dir.
 * 3. Yanıttan değişkenleri çek (türleriyle). Çekilenler bağlama eklenir ve sonuçla birlikte döner; senaryo
 *    sonraki adımlara aktarır.
 * 4. Doğrulamaları uygula (beklenen değerde {{degisken}} kullanılabilir, çekilenler dahil). Beklenen değer bir
 *    formül de olabilir ({{once}} - {{tutar}}); önce hesaplanır, sonra karşılaştırılır (bkz. expression.Expression).
 * 5. Regresyon kontrolü açıksa yanıtı referans yanıtla karşılaştır (RegressionService).
 *
 * İstek gönderilemezse (izinsiz adres, bağlantı hatası, zaman aşımı) bu bir HTTP hatası değil,
 * testin başarısız sonucudur: bir suite'te tek testin hatası diğerlerini durdurmamalı.
 */
@Component
public class TestRunner {

    private static final Logger log = LoggerFactory.getLogger(TestRunner.class);

    // Ekrana dönen gerçek değerlerin üst sınırı; büyük gövdenin tamamı zaten "exchange" içinde.
    private static final int MAX_ACTUAL_LENGTH = 1000;

    private final RequestAttempts requestAttempts;
    private final RegressionService regressionService;

    TestRunner(RequestAttempts requestAttempts, RegressionService regressionService) {
        this.requestAttempts = requestAttempts;
        this.regressionService = regressionService;
    }

    /** Her yanıtın otomatik adım çıktısı: HTTP durum kodu, senaryoda {{steps.anahtar.httpStatus}} (sayı). */
    public static final String HTTP_STATUS = "httpStatus";

    /**
     * @param response ekrana/API'ye dönecek maskeli sonuç
     * @param outputs  adım çıktıları, türleriyle, MASKESİZ; yalnızca backend içinde: httpStatus ve yanıttan
     *                 çekilen değişkenler (aynı adla çekilen bir değişken httpStatus'un yerine geçer). İstek
     *                 gönderilemediyse boş.
     */
    public record Outcome(TestRunResponse response, Map<String, TypedValue> outputs) {
    }

    /** Senaryo dışında (tek test, takım): adım anahtarı yok. */
    public Outcome run(TestCaseResponse testCase, Environment environment, VariableContext context,
                       boolean regressionCheck, RunLimiter.RunDeadline deadline) {
        return run(testCase, environment, context, regressionCheck, null, deadline);
    }

    /**
     * @param context         çalıştırmanın değişkenleri (bkz. VariableContext). Test yanıttan çektiklerini buna
     *                        düz ad olarak EKLER: aynı testin doğrulamaları ve senaryonun sonraki adımları görsün.
     * @param regressionCheck false: regresyon kontrolü yapılmaz (sonuçta regression null). Veri setli senaryoda
     *                        (V18) her satırın girdisi farklı olduğundan yanıtlar da farklıdır; tek bir referans
     *                        yanıtla karşılaştırmak her satırda yanlış alarm verir, ilk satırın yanıtı da referans
     *                        olarak kaydedilirdi.
     * @param stepKey         senaryo adımının anahtarı; null değilse çıktılar (outputs) bağlama
     *                        {{steps.stepKey.ad}} olarak DOĞRULAMALARDAN ÖNCE yazılır: adımın kendi doğrulamaları
     *                        da {{steps.stepKey.httpStatus}} gibi kendi çıktısını kullanabilsin.
     * @param deadline        çalıştırmanın süre sınırı: tekrar denemeden önceki bekleme buna sığmalı
     */
    public Outcome run(TestCaseResponse testCase, Environment environment, VariableContext context,
                       boolean regressionCheck, String stepKey, RunLimiter.RunDeadline deadline) {
        Instant startedAt = Instant.now();
        // {{env.x}} ve {{secret.x}} bu testin gittiği ortamdan okunur.
        TemplateResolver.Lookup lookup = ref -> context.lookup(ref, environment.getId());

        // 1. Değişkenleri doldur. Gövde JSON'sa değerler türleriyle yazılır (bkz. TemplateResolver.resolveBody).
        Set<String> missing = new LinkedHashSet<>();
        RequestSpec spec = new RequestSpec(
                testCase.method(),
                testCase.path(),
                resolveMap(testCase.pathParams(), lookup, missing),
                testCase.queryParams().stream()
                        .map(q -> new QueryParam(q.name(), TemplateResolver.resolveText(q.value(), lookup, missing)))
                        .toList(),
                testCase.headers().stream()
                        .map(h -> new HttpHeader(h.name(), TemplateResolver.resolveText(h.value(), lookup, missing)))
                        .toList(),
                TemplateResolver.resolveBody(testCase.body(), lookup, missing));
        if (!missing.isEmpty()) {
            return failed(testCase, environment, startedAt, "Tanımsız değişken: " + String.join(", ", missing),
                    false, null, regressionCheck);
        }

        // 2. Gönder (gerekirse tekrar dene)
        RequestAttempts.Sent sent = requestAttempts.send(environment, spec, context.secretValues(),
                testCase.retryAttempts(), deadline);
        if (sent.execution() == null) {
            return failed(testCase, environment, startedAt, sent.error(), sent.ambiguous(), sent.attempts(),
                    regressionCheck);
        }
        Execution execution = sent.execution();
        ResponseInspector inspector = new ResponseInspector(execution);

        // 3. Değişken çekme. Doğrulamalardan önce: çekilen bir token (ör. accessToken) maskeleyiciye
        //    eklensin, yanıt gövdesinde ve doğrulama sonuçlarında da görünmesin.
        List<Actual> extractedValues = new ArrayList<>();
        Map<String, TypedValue> extracted = new LinkedHashMap<>();
        for (Extraction extraction : testCase.extractions()) {
            Actual actual = switch (extraction.source()) {
                case JSON_PATH -> inspector.jsonPath(extraction.expression());
                case HEADER -> inspector.header(extraction.expression());
            };
            extractedValues.add(actual);
            if (actual.present()) {
                context.put(extraction.variable(), actual.typed());
                extracted.put(extraction.variable(), actual.typed());
            }
        }
        Map<String, TypedValue> outputs = new LinkedHashMap<>();
        outputs.put(HTTP_STATUS, TypedValue.number(String.valueOf(execution.response().status())));
        outputs.putAll(extracted);
        if (stepKey != null) {
            context.putStep(stepKey, outputs);
        }
        SecretMasker masker = execution.masker().withSecrets(context.secretValues());
        List<ExtractionResult> extractionResults = new ArrayList<>();
        for (int i = 0; i < extractedValues.size(); i++) {
            Extraction extraction = testCase.extractions().get(i);
            Actual actual = extractedValues.get(i);
            String notFound = actual.problem() != null ? actual.problem() : "Yanıtta bulunamadı";
            if (actual.present()) {
                extractionResults.add(new ExtractionResult(extraction.variable(), extraction.source(),
                        extraction.expression(), true, displayValue(extraction.variable(), actual.value(), masker), null));
            } else if (extraction.allowsMissing()) {
                // İsteğe bağlı: yokluğu testi düşürmez, değişken tanımsız kalır. Onu kullanan sonraki adımlara koşul
                // konur ({{data.beklenen}} == 'SUCCESS' gibi); temizlik adımları ise kendiliğinden atlanır.
                extractionResults.add(new ExtractionResult(extraction.variable(), extraction.source(),
                        extraction.expression(), true, null, notFound + " (isteğe bağlı, değişken boş kaldı)"));
            } else {
                extractionResults.add(new ExtractionResult(extraction.variable(), extraction.source(),
                        extraction.expression(), false, null, notFound));
            }
        }

        // 4. Doğrulamalar
        List<AssertionResult> assertionResults = new ArrayList<>();
        for (Assertion assertion : testCase.assertions()) {
            assertionResults.add(evaluate(assertion, inspector, lookup, masker));
        }

        boolean passed = assertionResults.stream().allMatch(AssertionResult::passed)
                && extractionResults.stream().allMatch(ExtractionResult::passed);

        // 5. Regresyon: yanıtı referans yanıtla karşılaştır (test case'te açıksa). Maskeli yanıt kullanılır;
        //    referans da maskeli saklandığı için iki taraf aynı biçimde karşılaştırılır.
        ExchangeView exchange = ExchangeView.from(execution, masker);
        RegressionResult regression = regressionCheck
                ? regressionService.check(testCase, environment, exchange, passed, startedAt)
                : null;
        if (regression != null && regression.failed()) {
            passed = false;
        }
        log.info("Test çalıştı: '{}' ortam={} -> {} ({} doğrulama{})", testCase.name(), environment.getName(),
                passed ? "GEÇTİ" : "KALDI", assertionResults.size(),
                regression == null ? "" : ", regresyon " + regression.status());

        TestRunResponse response = new TestRunResponse(testCase.id(), testCase.projectId(), testCase.name(), environment.getId(),
                environment.getName(), startedAt, passed, false, null, exchange, assertionResults, extractionResults,
                regression, sent.attempts(), null);
        return new Outcome(response, outputs);
    }

    private static AssertionResult evaluate(Assertion assertion, ResponseInspector inspector,
                                            TemplateResolver.Lookup lookup, SecretMasker masker) {
        if (assertion.formula()) {
            return evaluateFormula(assertion, inspector, lookup, masker);
        }
        Set<String> missing = new LinkedHashSet<>();
        String expected = TemplateResolver.resolveText(assertion.expected(), lookup, missing);
        if (!missing.isEmpty()) {
            return new AssertionResult(assertion.type(), assertion.target(), assertion.operator(),
                    masker.maskText(expected), null, false, null, "Tanımsız değişken: " + String.join(", ", missing));
        }
        return compare(assertion, expected, null, inspector, masker);
    }

    /**
     * Formüllü doğrulama: önce beklenen değer hesaplanır ({{once}} - {{tutar}} → 849.50), sonra yanıttaki değer
     * onunla normal doğrulama gibi karşılaştırılır.
     */
    private static AssertionResult evaluateFormula(Assertion assertion, ResponseInspector inspector,
                                                   TemplateResolver.Lookup lookup, SecretMasker masker) {
        // Formüldeki her değişken BİR KEZ okunur: ekranda gösterilen değer ile hesapta kullanılan aynı olsun.
        // {{fn.randomInt()}} gibi her okunuşta yeni değer üreten fonksiyonlarda bu önemli.
        TemplateResolver.Lookup once = TemplateResolver.readOnce(lookup);
        Set<String> missing = new LinkedHashSet<>();
        String calculation = shorten(masker.maskText(TemplateResolver.resolveText(assertion.expected(), once, missing)));
        if (!missing.isEmpty()) {
            return new AssertionResult(assertion.type(), assertion.target(), assertion.operator(), null,
                    calculation, false, null, "Tanımsız değişken: " + String.join(", ", missing));
        }
        String expected;
        try {
            expected = Expression.parse(assertion.expected()).evaluate(once).text();
        } catch (ExpressionException e) {
            // Mesaj bir değeri içerebilir ("sayı olmalı, değer: 'abc'"); sır ise maskelensin. Önce maskele, sonra
            // kısalt: yarıda kesilmiş bir sır maskeleyicinin aradığı metne uymazdı.
            return new AssertionResult(assertion.type(), assertion.target(), assertion.operator(), null,
                    calculation, false, null, shorten(masker.maskText("Formül hesaplanamadı: " + e.getMessage())));
        }
        return compare(assertion, expected, calculation, inspector, masker);
    }

    private static AssertionResult compare(Assertion assertion, String expected, String calculation,
                                           ResponseInspector inspector, SecretMasker masker) {
        AssertionEvaluator.Outcome outcome = AssertionEvaluator.evaluate(assertion, expected, inspector);
        return new AssertionResult(assertion.type(), assertion.target(), assertion.operator(),
                masker.maskText(expected), calculation, outcome.passed(), shorten(masker.maskText(outcome.actual())),
                outcome.message());
    }

    private Outcome failed(TestCaseResponse testCase, Environment environment, Instant startedAt, String error,
                           boolean ambiguous, List<TestRunResponse.Attempt> attempts, boolean regressionCheck) {
        log.info("Test {}: '{}' ortam={} -> {}", ambiguous ? "sonucu BELİRSİZ" : "çalıştırılamadı", testCase.name(),
                environment.getName(), error);
        TestRunResponse response = new TestRunResponse(testCase.id(), testCase.projectId(), testCase.name(), environment.getId(),
                environment.getName(), startedAt, false, ambiguous, error, null, List.of(), List.of(),
                regressionCheck ? regressionService.check(testCase, environment, null, false, startedAt) : null,
                attempts, null);
        return new Outcome(response, Map.of());
    }

    private static Map<String, String> resolveMap(Map<String, String> values, TemplateResolver.Lookup lookup,
                                                  Set<String> missing) {
        Map<String, String> result = new HashMap<>();
        values.forEach((name, value) -> result.put(name, TemplateResolver.resolveText(value, lookup, missing)));
        return result;
    }

    static boolean isSecretName(String name) {
        // Kural tek yerde (Variables): senaryo varsayılanları da aynı kuralla sır olanları reddeder.
        return Variables.isSecretName(name);
    }

    private static String displayValue(String variable, String value, SecretMasker masker) {
        return isSecretName(variable) ? SecretMasker.MASK : shorten(masker.maskText(value));
    }

    private static String shorten(String value) {
        if (value == null || value.length() <= MAX_ACTUAL_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_ACTUAL_LENGTH) + "… (" + value.length() + " karakter)";
    }
}
