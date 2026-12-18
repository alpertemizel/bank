package com.demir.testhub.report;

import com.demir.testhub.history.RunKind;
import com.demir.testhub.history.RunStatus;
import com.demir.testhub.history.RunSummaryResponse;
import com.demir.testhub.history.RunTrigger;
import com.demir.testhub.report.JUnitReport.Case;
import com.demir.testhub.report.JUnitReport.Outcome;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import tools.jackson.databind.json.JsonMapper;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Rapor kuralları; Spring ve veritabanı olmadan (hızlı birim testi). */
class JUnitReportBuilderTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void cancelledSuiteIsNeverGreenEvenIfEveryExecutedTestPassed() {
        JUnitReport report = build(RunKind.SUITE, RunStatus.CANCELLED, false, """
                {"stopReason": "Çalıştırma iptal edildi; kalan 1 test çalıştırılmadı.",
                 "environments": [{"projectId": 3, "projectName": "PayHub"}],
                 "results": [{"projectId": 3, "testCaseName": "Bakiye", "passed": true, "exchange": {"durationMs": 40}}]}
                """);

        assertThat(report.hasProblems()).isTrue();
        assertThat(report.suites().getFirst().cases().getFirst())
                .isEqualTo(new Case("PayHub", "Bakiye", 40, Outcome.PASSED, null, null));
        assertThat(report.suites().getLast().cases().getFirst().message()).contains("iptal edildi");
    }

    @Test
    void interruptedRunWithoutResultIsReportedAsError() {
        JUnitReport report = JUnitReportBuilder.build(summary(RunKind.SCENARIO, RunStatus.INTERRUPTED, false), null);

        assertThat(report.suites()).hasSize(1);
        assertThat(report.suites().getFirst().cases().getFirst().outcome()).isEqualTo(Outcome.ERROR);
    }

    @Test
    void failedCleanupDoesNotFailAPassedScenario() {
        JUnitReport report = build(RunKind.SCENARIO, RunStatus.COMPLETED, true, """
                {"iterations": null, "cleanupWarning": "Temizlik tamamlanamadı",
                 "steps": [{"position": 1, "key": "olustur", "phase": "MAIN", "name": "Oluştur", "status": "PASSED"},
                           {"position": 2, "key": "onay", "phase": "MAIN", "name": "Onayla", "status": "SKIPPED",
                            "message": "Koşul sağlanmadı"},
                           {"position": 3, "key": "sil", "phase": "CLEANUP", "name": "Sil", "status": "FAILED"}]}
                """);

        assertThat(report.hasProblems()).isFalse();
        assertThat(report.suites()).hasSize(1);
        assertThat(report.suites().getFirst().note()).isEqualTo("Temizlik tamamlanamadı");
        assertThat(report.suites().getFirst().cases()).extracting(Case::name, Case::outcome, Case::message)
                .containsExactly(tuple("olustur: Oluştur", Outcome.PASSED, null),
                        tuple("onay: Onayla", Outcome.SKIPPED, "Koşul sağlanmadı"));
    }

    @Test
    void everyDatasetRowBecomesItsOwnSuite() {
        JUnitReport report = build(RunKind.SCENARIO, RunStatus.COMPLETED, false, """
                {"steps": [], "iterations": [
                  {"index": 1, "data": {"tip": "EFT", "tutar": "100"}, "durationMs": 20,
                   "steps": [{"position": 1, "key": "transfer", "name": "Transfer", "status": "PASSED"}]},
                  {"index": 2, "data": {"tip": "FAST", "tutar": "5"}, "durationMs": 30,
                   "steps": [{"position": 1, "key": "transfer", "name": "Transfer", "status": "AMBIGUOUS",
                              "result": {"passed": false, "ambiguous": true, "error": "Yanıt gelmedi"}}]}]}
                """);

        assertThat(report.suites()).extracting(JUnitReport.Suite::name)
                .containsExactly("Akış [1] tip=EFT, tutar=100", "Akış [2] tip=FAST, tutar=5");
        Case ambiguous = report.suites().getLast().cases().getFirst();
        assertThat(ambiguous.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(ambiguous.message()).isEqualTo("BELİRSİZ: Yanıt gelmedi");
    }

    @Test
    void xmlStaysReadableWithSpecialAndIllegalCharacters() throws Exception {
        JUnitReport report = build(RunKind.TEST, RunStatus.COMPLETED, false, """
                {"projectId": 3, "testCaseName": "A & B <x>", "passed": false, "assertions": [
                  {"type": "JSON_PATH", "target": "$.ad", "operator": "EQUALS", "expected": "\\"ş\\"",
                   "actual": "<b>\\u0000</b>", "passed": false}]}
                """);

        Document xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(JUnitXmlWriter.write(report)));
        Element testCase = (Element) xml.getElementsByTagName("testcase").item(0);
        assertThat(testCase.getAttribute("name")).isEqualTo("A & B <x>");
        Element failure = (Element) testCase.getElementsByTagName("failure").item(0);
        assertThat(failure.getAttribute("message"))
                .isEqualTo("Doğrulama kaldı: JSON_PATH $.ad EQUALS; beklenen: \"ş\", gerçek: <b>\uFFFD</b>");
        assertThat(xml.getDocumentElement().getAttribute("failures")).isEqualTo("1");
        assertThat(xml.getDocumentElement().getAttribute("time")).isEqualTo("1.250");
    }

    private static org.assertj.core.groups.Tuple tuple(Object... values) {
        return org.assertj.core.groups.Tuple.tuple(values);
    }

    private static JUnitReport build(RunKind kind, RunStatus status, boolean passed, String result) {
        return JUnitReportBuilder.build(summary(kind, status, passed), JSON.readTree(result));
    }

    private static RunSummaryResponse summary(RunKind kind, RunStatus status, boolean passed) {
        return new RunSummaryResponse(42L, List.of(3L), kind, 7L, "Akış", 1L, "DEV", Instant.EPOCH, 1250, passed,
                1, 2, RunTrigger.CI, null, false, status, null);
    }
}
