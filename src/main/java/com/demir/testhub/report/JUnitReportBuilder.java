package com.demir.testhub.report;

import com.demir.testhub.history.RunStatus;
import com.demir.testhub.history.RunSummaryResponse;
import com.demir.testhub.report.JUnitReport.Case;
import com.demir.testhub.report.JUnitReport.Outcome;
import com.demir.testhub.report.JUnitReport.Suite;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Geçmişteki bir çalıştırmanın sonucundan JUnit raporu kurar.
 *
 * Kaynak, run_record.result'taki JSON: ekranda görünenin aynısı ve ZATEN MASKELİ; bu yüzden raporda da sır çıkmaz.
 * İstek/yanıt gövdeleri yine de yazılmaz: rapor CI sunucusuna gider, TestHub'ın saklama süresi orada geçerli değildir.
 *
 * Neden JSON ağacı (JsonNode), neden ScenarioRunResponse nesnesi değil? Eski kayıtlarda sonradan eklenen alanlar yok;
 * ağaçta olmayan alan sorun çıkarmaz ("path" eksik alanda hata vermez), nesneye çevirmek ise hata verebilirdi.
 *
 * Eşleme:
 *   test seti              bir testsuite; her test bir testcase
 *   senaryo                bir testsuite; her ana adım bir testcase
 *   veri setli senaryo     her satır (iterasyon) bir testsuite
 *   tek test               bir testsuite, bir testcase
 *
 * Değişmez kural: rapor ancak çalıştırma GEÇTİYSE temizdir. Süre sınırı ya da iptal yüzünden kalan bir çalıştırmada tek
 * tek testler geçmiş olabilir; o zaman rapora "Çalıştırma tamamlandı" adlı bir hata eklenir ki CI yeşil görünmesin.
 */
final class JUnitReportBuilder {

    private static final int MAX_TEXT = 500;
    private static final int MAX_ROW_LABEL = 120;

    private final RunSummaryResponse run;
    private final JsonNode result;
    private final Map<Long, String> projectNames = new HashMap<>();

    /** @param result sonucun JSON ağacı; çalıştırma sonuç yazılamadan yarıda kaldıysa null */
    private JUnitReportBuilder(RunSummaryResponse run, JsonNode result) {
        this.run = run;
        this.result = result;
    }

    static JUnitReport build(RunSummaryResponse run, JsonNode result) {
        return new JUnitReportBuilder(run, result).build();
    }

    private JUnitReport build() {
        List<Suite> suites = new ArrayList<>();
        if (result != null) {
            result.path("environments").forEach(e ->
                    projectNames.put(e.path("projectId").asLong(0), e.path("projectName").asString("")));
            switch (run.kind()) {
                case TEST -> suites.add(suite(run.targetName(), List.of(testCase(result)), null));
                case SUITE -> {
                    List<Case> cases = new ArrayList<>();
                    result.path("results").forEach(test -> cases.add(testCase(test)));
                    suites.add(suite(run.targetName(), cases, null));
                }
                case SCENARIO -> scenario(suites);
            }
        }
        JUnitReport report = new JUnitReport(run.targetName(), run.durationMs(), suites);
        boolean clean = run.status() == RunStatus.COMPLETED && run.passed();
        String stopReason = result == null ? null : text(result, "stopReason");
        if (!clean && (stopReason != null || run.status() != RunStatus.COMPLETED || !report.hasProblems())) {
            suites.add(suite(run.targetName(), List.of(new Case(run.targetName(), "Çalıştırma tamamlandı", 0,
                    Outcome.ERROR, stopReason != null ? stopReason : unfinishedMessage(), null)), null));
        }
        return report;
    }

    private String unfinishedMessage() {
        return switch (run.status()) {
            case CANCELLED -> "Çalıştırma iptal edildi.";
            case INTERRUPTED -> "Çalıştırma yarıda kaldı (uygulama kapandı ya da beklenmeyen bir hata oldu).";
            default -> "Çalıştırma kaldı (" + run.passedCount() + "/" + run.totalCount() + ").";
        };
    }

    private void scenario(List<Suite> suites) {
        JsonNode iterations = result.path("iterations");
        if (!iterations.isArray()) {
            suites.add(suite(run.targetName(), steps(result.path("steps"), run.targetName()),
                    text(result, "cleanupWarning")));
            return;
        }
        for (JsonNode iteration : iterations) {
            String name = run.targetName() + " [" + iteration.path("index").asInt(0) + "] "
                    + shorten(rowLabel(iteration.path("data")), MAX_ROW_LABEL);
            List<Case> cases = steps(iteration.path("steps"), name);
            if (cases.isEmpty()) {
                // Süre sınırı ya da iptal yüzünden hiç başlamayan satır.
                cases = List.of(new Case(name, "İterasyon", 0, Outcome.SKIPPED, "Çalıştırılmadı", null));
            }
            suites.add(new Suite(name, run.startedAt(), iteration.path("durationMs").asLong(0), properties(), cases,
                    text(iteration, "cleanupWarning")));
        }
    }

    /** "tip=EFT, tutar=100": hangi satırın kaldığı raporda da okunsun. */
    private static String rowLabel(JsonNode data) {
        List<String> parts = new ArrayList<>();
        data.properties().forEach(e -> parts.add(e.getKey() + "=" + e.getValue().asString("")));
        return String.join(", ", parts);
    }

    /** Temizlik adımları senaryonun sonucunu değiştirmez; testcase olsalar CI'ı haksız yere kırmızı yaparlardı. */
    private List<Case> steps(JsonNode steps, String className) {
        List<Case> cases = new ArrayList<>();
        for (JsonNode step : steps) {
            if (!"CLEANUP".equals(text(step, "phase"))) {
                cases.add(step(step, className));
            }
        }
        return cases;
    }

    private Case step(JsonNode step, String className) {
        String key = text(step, "key");
        String title = firstNonNull(text(step, "name"), text(step, "testCaseName"), "Adım");
        String name = (key == null ? step.path("position").asInt(0) + "." : key + ":") + " " + title;
        JsonNode test = step.path("result");
        long durationMs = step.path("durationMs").isNumber() ? step.path("durationMs").asLong() : responseMs(test);
        String message = text(step, "message");
        return switch (firstNonNull(text(step, "status"), "FAILED")) {
            case "PASSED" -> new Case(className, name, durationMs, Outcome.PASSED, null, null);
            case "SKIPPED" -> new Case(className, name, 0, Outcome.SKIPPED,
                    firstNonNull(message, "Önceki adım kaldığı için çalıştırılmadı"), null);
            default -> {
                List<String> problems = new ArrayList<>(problems(test));
                if (message != null) {
                    problems.addFirst(message);
                }
                step.path("variables").forEach(v -> {
                    if (text(v, "error") != null) {
                        problems.add("{{" + v.path("name").asString("") + "}}: " + text(v, "error"));
                    }
                });
                yield failed(className, name, durationMs, test, problems);
            }
        };
    }

    /** Test setindeki bir test ya da tek test çalıştırması (TestRunResponse). */
    private Case testCase(JsonNode test) {
        String className = projectNames.getOrDefault(test.path("projectId").asLong(0), run.targetName());
        String name = firstNonNull(text(test, "testCaseName"), run.targetName());
        if (test.path("passed").asBoolean(false)) {
            return new Case(className, name, responseMs(test), Outcome.PASSED, null, null);
        }
        return failed(className, name, responseMs(test), test, problems(test));
    }

    private static Case failed(String className, String name, long durationMs, JsonNode test, List<String> problems) {
        // İstek sonuçlanamadıysa (gönderilemedi, yanıt gelmedi) bu bir doğrulama hatası değil: JUnit'te "error".
        boolean error = test.path("ambiguous").asBoolean(false) || text(test, "error") != null;
        String message = problems.isEmpty() ? "Kaldı" : problems.getFirst();
        List<String> details = new ArrayList<>(problems);
        JsonNode exchange = test.path("exchange");
        if (exchange.isObject()) {
            details.add("Yanıt: HTTP " + exchange.path("status").asInt(0) + ", " + responseMs(test) + " ms");
        }
        return new Case(className, name, durationMs, error ? Outcome.ERROR : Outcome.FAILED, message,
                String.join("\n", details));
    }

    /** Testin kalma nedenleri, her biri bir satır. */
    private static List<String> problems(JsonNode test) {
        List<String> problems = new ArrayList<>();
        if (text(test, "error") != null) {
            problems.add((test.path("ambiguous").asBoolean(false) ? "BELİRSİZ: " : "") + text(test, "error"));
        }
        for (JsonNode a : test.path("assertions")) {
            if (a.path("passed").asBoolean(false)) {
                continue;
            }
            String target = text(a, "target");
            String message = text(a, "message");
            problems.add("Doğrulama kaldı: " + a.path("type").asString("") + (target == null ? "" : " " + target) + " "
                    + a.path("operator").asString("") + "; beklenen: " + shown(a, "expected") + ", gerçek: "
                    + shown(a, "actual") + (message == null ? "" : " (" + message + ")"));
        }
        for (JsonNode e : test.path("extractions")) {
            if (!e.path("passed").asBoolean(false)) {
                problems.add("Değişken çekilemedi: " + e.path("variable").asString("") + " ← "
                        + e.path("expression").asString("") + (text(e, "message") == null ? "" : " (" + text(e, "message") + ")"));
            }
        }
        JsonNode regression = test.path("regression");
        if ("FAILED".equals(text(regression, "status"))) {
            problems.add("Regresyon: " + firstNonNull(text(regression, "message"), "referans yanıttan farklı"));
        }
        return problems;
    }

    private static String shown(JsonNode node, String field) {
        String value = text(node, field);
        return value == null ? "yok" : shorten(value, MAX_TEXT);
    }

    private static long responseMs(JsonNode test) {
        return test.path("exchange").path("durationMs").asLong(0);
    }

    private Suite suite(String name, List<Case> cases, String note) {
        return new Suite(name, run.startedAt(), run.durationMs(), properties(), cases, note);
    }

    private Map<String, String> properties() {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("testhub.runId", String.valueOf(run.id()));
        properties.put("testhub.environment", run.environmentName());
        properties.put("testhub.status", run.status().name());
        if (run.rerunOf() != null) {
            properties.put("testhub.rerunOf", String.valueOf(run.rerunOf()));
        }
        return properties;
    }

    /** Alanın metni; alan yoksa, null'sa ya da boşsa null. */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        String text = value.asString("");
        return text.isBlank() ? null : text;
    }

    private static String firstNonNull(String... values) {
        for (String value : values) {
            if (value != null) {
                return value;
            }
        }
        return "";
    }

    private static String shorten(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
