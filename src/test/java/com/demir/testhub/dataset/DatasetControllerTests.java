package com.demir.testhub.dataset;

import com.demir.testhub.TestcontainersConfiguration;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import com.demir.testhub.scenario.ScenarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Veri seti uç noktaları: kaydetme kuralları, CSV/JSON içe aktarma önizlemesi, kullanılan veri setinin silinmemesi.
 * Veri setiyle senaryo çalıştırma ScenarioControllerTests'te.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DatasetControllerTests {

    private final MockMvcTester mvc;
    private final DatasetRepository datasetRepository;
    private final ScenarioRepository scenarioRepository;
    private final ProjectRepository projectRepository;

    @Autowired
    DatasetControllerTests(MockMvcTester mvc, DatasetRepository datasetRepository,
                           ScenarioRepository scenarioRepository, ProjectRepository projectRepository) {
        this.mvc = mvc;
        this.datasetRepository = datasetRepository;
        this.scenarioRepository = scenarioRepository;
        this.projectRepository = projectRepository;
    }

    @BeforeEach
    void setUp() {
        // Senaryo veri setine başvurur; önce senaryolar silinmeli.
        scenarioRepository.deleteAll();
        datasetRepository.deleteAll();
    }

    @Test
    void createGetListUpdateAndDelete() {
        MvcTestResult created = save("""
                {"name": "Transfer verileri", "description": "Pozitif ve negatif durumlar",
                 "columns": ["amount", "currency", "expectedCode"],
                 "rows": [{"amount": "1000", "currency": "KGS", "expectedCode": "SUCCESS"},
                          {"amount": "0", "expectedCode": "INVALID_AMOUNT"}]}
                """);
        assertThat(created).hasStatus(HttpStatus.CREATED);
        long id = idFrom(created);

        MvcTestResult got = mvc.get().uri("/api/datasets/{id}", id).exchange();
        assertThat(got).hasStatusOk();
        assertThat(got).bodyJson().extractingPath("$.columns").asArray().containsExactly("amount", "currency", "expectedCode");
        // Satırda olmayan sütun boş metin olur.
        assertThat(got).bodyJson().extractingPath("$.rows[1].currency").isEqualTo("");
        assertThat(got).bodyJson().extractingPath("$.rows[0].amount").isEqualTo("1000");
        assertThat(got).bodyJson().extractingPath("$.usedBy").asArray().isEmpty();

        MvcTestResult list = mvc.get().uri("/api/datasets").exchange();
        assertThat(list).bodyJson().extractingPath("$[0].rowCount").isEqualTo(2);
        // Listede satırların kendisi gelmez (1000 satır × N veri seti sayfayı yavaşlatırdı), yalnızca sayısı.
        assertThat(list).bodyJson().doesNotHavePath("$[0].rows");

        // Sütun çıkarılınca satırlardaki değeri de gönderilmemeli; gönderilirse "bilinmeyen sütun".
        MvcTestResult updated = mvc.put().uri("/api/datasets/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Transfer verileri v2", "columns": ["amount", "expectedCode"],
                         "rows": [{"amount": "5", "expectedCode": "SUCCESS"}]}
                        """)
                .exchange();
        assertThat(updated).hasStatusOk();
        assertThat(updated).bodyJson().extractingPath("$.name").isEqualTo("Transfer verileri v2");
        assertThat(updated).bodyJson().extractingPath("$.rows.length()").isEqualTo(1);
        assertThat(updated).bodyJson().extractingPath("$.description").isNull();

        assertThat(mvc.delete().uri("/api/datasets/{id}", id)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/datasets/{id}", id)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void invalidContentIsRejected() {
        // Sütun adı {{data.x}} olarak kullanılacak: boşluk ve Türkçe karakter olmaz.
        assertBadRequest("{\"name\": \"a\", \"columns\": [\"Beklenen sonuç\"]}", "Geçersiz sütun adı");
        // Veri seti düz metin saklanır: sır gibi sütun adı olmaz.
        assertBadRequest("{\"name\": \"a\", \"columns\": [\"password\"]}", "Sır gibi");
        assertBadRequest("{\"name\": \"a\", \"columns\": [\"Amount\", \"amount\"]}", "iki kez");
        assertBadRequest("{\"name\": \"a\", \"columns\": [\"amount\"], \"rows\": [{\"tutar\": \"1\"}]}",
                "1. satırda bilinmeyen sütun");
        assertBadRequest("{\"name\": \"a\", \"columns\": []}", "en az bir sütun");

        assertThat(save("{\"name\": \"Aynı\", \"columns\": [\"a\"]}")).hasStatus(HttpStatus.CREATED);
        assertThat(save("{\"name\": \"Aynı\", \"columns\": [\"a\"]}")).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void csvIsParsedWithoutSaving() {
        // Türkçe Excel biçimi: ";" ayraç, başlıkta boşluk, tırnaklı değer.
        MvcTestResult result = parse("CSV", "amount ; currency\n1000;KGS\n\"10,50\";USD\n");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.columns").asArray().containsExactly("amount", "currency");
        assertThat(result).bodyJson().extractingPath("$.rows[1].amount").isEqualTo("10,50");
        assertThat(result).bodyJson().extractingPath("$.rows[1].currency").isEqualTo("USD");
        assertThat(datasetRepository.count()).isZero();

        MvcTestResult tooMany = parse("CSV", "a,b\n1,2,3");
        assertThat(tooMany).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(tooMany).bodyJson().extractingPath("$.detail").asString().contains("1. veri satırında 3 değer");
    }

    @Test
    void jsonIsParsedKeepingDecimalsAsWritten() {
        MvcTestResult result = parse("JSON", """
                [{"amount": 10.50, "currency": "KGS", "ok": true, "note": null},
                 {"amount": 0, "extra": "x"}]
                """);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.columns").asArray()
                .containsExactly("amount", "currency", "ok", "note", "extra");
        // double'a çevrilseydi "10.5" olurdu.
        assertThat(result).bodyJson().extractingPath("$.rows[0].amount").isEqualTo("10.50");
        assertThat(result).bodyJson().extractingPath("$.rows[0].ok").isEqualTo("true");
        assertThat(result).bodyJson().extractingPath("$.rows[0].note").isEqualTo("");
        assertThat(result).bodyJson().extractingPath("$.rows[1].currency").isEqualTo("");

        assertThat(parse("JSON", "{\"amount\": 1}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(parse("JSON", "[{\"amount\": {\"value\": 1}}]")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(parse("JSON", "[{\"amount\": ")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void columnTypesAreValidatedAndReturned() {
        MvcTestResult created = save("""
                {"name": "Türlü", "columns": ["amount", "active", "currency"],
                 "columnTypes": {"amount": "NUMBER", "active": "BOOLEAN"},
                 "rows": [{"amount": "10.50", "active": "TRUE", "currency": "KGS"}, {"amount": "", "active": "false"}]}
                """);

        assertThat(created).hasStatus(HttpStatus.CREATED);
        // Türü verilmeyen sütun Metin; doğru/yanlış değerleri küçük harfe çevrilir; boş hücre her türde serbest.
        assertThat(created).bodyJson().extractingPath("$.columnTypes")
                .isEqualTo(java.util.Map.of("amount", "NUMBER", "active", "BOOLEAN", "currency", "TEXT"));
        assertThat(created).bodyJson().extractingPath("$.rows[0].active").isEqualTo("true");
        assertThat(mvc.get().uri("/api/datasets")).bodyJson().extractingPath("$[0].columnTypes.amount").isEqualTo("NUMBER");

        assertBadRequest("""
                {"name": "a", "columns": ["amount"], "columnTypes": {"amount": "NUMBER"}, "rows": [{"amount": "10,50"}]}""",
                "Ondalık ayırıcı nokta olmalı");
        assertBadRequest("""
                {"name": "a", "columns": ["amount"], "columnTypes": {"amount": "NUMBER"}, "rows": [{"amount": "007"}]}""",
                "'007' sayı değil");
        assertBadRequest("""
                {"name": "a", "columns": ["ok"], "columnTypes": {"ok": "BOOLEAN"}, "rows": [{"ok": "evet"}]}""",
                "true ya da false");
        assertBadRequest("""
                {"name": "a", "columns": ["a"], "columnTypes": {"b": "NUMBER"}}""", "Türü verilen sütun tabloda yok");
    }

    @Test
    void jsonImportInfersColumnTypes() {
        MvcTestResult result = parse("JSON", """
                [{"amount": 1000, "active": true, "currency": "KGS", "mixed": 1, "empty": null},
                 {"amount": 10.5, "active": false, "currency": "USD", "mixed": "x", "empty": null}]""");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.columnTypes.amount").isEqualTo("NUMBER");
        assertThat(result).bodyJson().extractingPath("$.columnTypes.active").isEqualTo("BOOLEAN");
        assertThat(result).bodyJson().extractingPath("$.columnTypes.currency").isEqualTo("TEXT");
        // Satırlara göre türü değişen sütun ve hep boş olan sütun Metin.
        assertThat(result).bodyJson().extractingPath("$.columnTypes.mixed").isEqualTo("TEXT");
        assertThat(result).bodyJson().extractingPath("$.columnTypes.empty").isEqualTo("TEXT");
        // CSV'de tür bilgisi yok: hepsi Metin.
        assertThat(parse("CSV", "amount\n1000")).bodyJson().extractingPath("$.columnTypes.amount").isEqualTo("TEXT");
    }

    @Test
    void datasetUsedByScenarioCannotBeDeleted() {
        long datasetId = idFrom(save("{\"name\": \"Kullanılan\", \"columns\": [\"a\"], \"rows\": [{\"a\": \"1\"}]}"));
        Project project = projectRepository.save(new Project("Veri seti API", null));
        MvcTestResult test = mvc.post().uri("/api/projects/{p}/test-cases", project.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Ping\", \"method\": \"GET\", \"path\": \"/ping\"}")
                .exchange();
        MvcTestResult scenario = mvc.post().uri("/api/scenarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Veri setli\", \"testCaseIds\": [" + idFrom(test) + "], \"datasetId\": " + datasetId + "}")
                .exchange();
        assertThat(scenario).hasStatus(HttpStatus.CREATED);
        assertThat(scenario).bodyJson().extractingPath("$.dataset.name").isEqualTo("Kullanılan");
        assertThat(scenario).bodyJson().extractingPath("$.dataset.rowCount").isEqualTo(1);

        MvcTestResult delete = mvc.delete().uri("/api/datasets/{id}", datasetId).exchange();
        assertThat(delete).hasStatus(HttpStatus.CONFLICT);
        assertThat(delete).bodyJson().extractingPath("$.detail").asString().contains("Veri setli");
        assertThat(mvc.get().uri("/api/datasets")).bodyJson().extractingPath("$[0].usedBy[0]").isEqualTo("Veri setli");

        scenarioRepository.deleteAll();
        projectRepository.delete(project);
        assertThat(mvc.delete().uri("/api/datasets/{id}", datasetId)).hasStatus(HttpStatus.NO_CONTENT);
    }

    private void assertBadRequest(String json, String message) {
        MvcTestResult result = save(json);
        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains(message);
    }

    private MvcTestResult save(String json) {
        return mvc.post().uri("/api/datasets")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    private MvcTestResult parse(String format, String content) {
        // JSON içinde metin: tırnak, ters bölü ve satır sonları kaçırılmalı.
        String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        return mvc.post().uri("/api/datasets/parse")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"format\": \"" + format + "\", \"content\": \"" + escaped + "\"}")
                .exchange();
    }

    private static long idFrom(MvcTestResult result) {
        return Long.parseLong(result.getResponse().getHeader("Location").replaceAll(".*/", ""));
    }
}
