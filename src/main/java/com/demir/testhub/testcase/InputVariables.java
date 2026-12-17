package com.demir.testhub.testcase;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.QueryParam;
import com.demir.testhub.variable.Placeholders;
import com.demir.testhub.variable.VariableRef;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Testlerin kullandığı değişkenleri kapsamlarına göre toplar: çalıştırmadan önce "musteriNo girilmeli",
 * "veri setinde amount sütunu yok", "DEV ortamında env.currency tanımlı değil" diyebilmek için.
 *
 * Dışarıdan istenenler (ofScenario / ofSuite) yalnızca DÜZ adlardır ({{musteriNo}}). Testleri TestRunner'ın
 * çalıştırdığı sırayla gezer ve "şu ana kadar bilinen" değişkenleri tutar:
 * 1. Testin isteğinde (path parametresi, query, başlık, gövde) geçen ad henüz bilinmiyorsa dışarıdan gelmeli.
 * 2. Test çalışınca yanıttan çektiği değişkenler (extraction) bilinir hale gelir.
 * 3. Doğrulamaların beklenen değerleri, aynı testin çektikleri de dahil bilinenleri kullanabilir.
 *
 * Senaryoda bilinenler adımdan adıma TAŞINIR (önceki adımın çektiği token sonraki adımda bilinir).
 * Takımda testler bağımsızdır: her test yalnızca dışarıdan gelenlerle başlar, bir testin çektiği diğerine geçmez.
 *
 * Diğer kapsamların değeri başka yerden gelir, dışarıdan istenmez:
 * data.* veri setinden (dataColumns), steps.* önceki adımdan (stepRefs), env.* / secret.* ortamdan
 * (environmentRefs), run.* ve fn.* sistemden.
 */
public final class InputVariables {

    private InputVariables() {
    }

    /** Bir testin isteğindeki ve doğrulamalarındaki başvurular, ayrı ayrı (adım kuralları ikisinde farklı). */
    public record TestRefs(List<VariableRef> request, List<VariableRef> assertions) {

        public List<VariableRef> all() {
            List<VariableRef> all = new ArrayList<>(request);
            all.addAll(assertions);
            return all;
        }
    }

    public static TestRefs refsOf(TestCaseResponse testCase) {
        List<VariableRef> request = new ArrayList<>();
        testCase.pathParams().values().forEach(v -> request.addAll(Placeholders.refsIn(v)));
        testCase.queryParams().stream().map(QueryParam::value).forEach(v -> request.addAll(Placeholders.refsIn(v)));
        testCase.headers().stream().map(HttpHeader::value).forEach(v -> request.addAll(Placeholders.refsIn(v)));
        request.addAll(Placeholders.refsIn(testCase.body()));
        List<VariableRef> assertions = new ArrayList<>();
        testCase.assertions().forEach(a -> assertions.addAll(Placeholders.refsIn(a.expected())));
        return new TestRefs(request, assertions);
    }

    /**
     * Testlerin {{data.x}} ile başvurduğu veri seti sütunları, ilk geçtikleri sırayla: ["amount", "currency"].
     * Senaryoya bağlı veri setinde bu sütunların hepsi olmalı.
     */
    public static List<String> dataColumns(List<TestCaseResponse> testCases) {
        Set<String> columns = new LinkedHashSet<>();
        for (TestCaseResponse testCase : testCases) {
            refsOf(testCase).all().stream()
                    .filter(ref -> ref.kind() == VariableRef.Kind.DATA)
                    .forEach(ref -> columns.add(ref.name()));
        }
        return List.copyOf(columns);
    }

    /** Testlerin {{steps.adim.x}} başvuruları, yazıldıkları haliyle (takım bunları kabul etmez). */
    public static List<String> stepRefs(List<TestCaseResponse> testCases) {
        Set<String> names = new LinkedHashSet<>();
        for (TestCaseResponse testCase : testCases) {
            refsOf(testCase).all().stream()
                    .filter(ref -> ref.kind() == VariableRef.Kind.STEP)
                    .forEach(ref -> names.add(ref.raw()));
        }
        return List.copyOf(names);
    }

    /**
     * Proje → o projenin testlerinin kullandığı {{env.x}} ve {{secret.x}} başvuruları. Çalıştırmadan önce seçilen
     * ortamda hepsinin tanımlı olduğu denetlenir (bkz. EnvironmentVariableService.valuesFor).
     */
    public static Map<Long, List<VariableRef>> environmentRefs(List<TestCaseResponse> testCases) {
        Map<Long, Map<String, VariableRef>> byProject = new LinkedHashMap<>();
        for (TestCaseResponse testCase : testCases) {
            refsOf(testCase).all().stream()
                    .filter(ref -> ref.kind() == VariableRef.Kind.ENV || ref.kind() == VariableRef.Kind.SECRET)
                    .forEach(ref -> byProject.computeIfAbsent(testCase.projectId(), p -> new LinkedHashMap<>())
                            .putIfAbsent(ref.raw(), ref));
        }
        Map<Long, List<VariableRef>> result = new LinkedHashMap<>();
        byProject.forEach((projectId, refs) -> result.put(projectId, List.copyOf(refs.values())));
        return result;
    }

    /** Senaryo: adımlar birbirine bağlı, çekilen değişkenler sonraki adımlara geçer. */
    public static List<String> ofScenario(List<TestCaseResponse> steps) {
        return collect(steps, true);
    }

    /**
     * Sırayla çalışan bir parça (Faz 3b): önce refs içindeki başvurular kullanılır, sonra produces içindeki düz adlar
     * bilinir hale gelir. Senaryo adımları bu parçalara bölünür:
     *   koşul                 → (koşulun başvuruları, —)
     *   test adımı            → (isteğin başvuruları, çektiği değişkenler), (doğrulamaların başvuruları, —)
     *   "değişken ata" adımı  → her atama için (formülün başvuruları, atanan ad)
     */
    public record Segment(List<VariableRef> refs, List<String> produces) {
    }

    /** Bir testin parçaları: önce istek (sonra çektikleri bilinir), sonra doğrulamalar. */
    public static List<Segment> segmentsOf(TestCaseResponse testCase) {
        TestRefs refs = refsOf(testCase);
        return List.of(
                new Segment(refs.request(), testCase.extractions().stream().map(Extraction::variable).toList()),
                new Segment(refs.assertions(), List.of()));
    }

    /** Sırayla çalışan parçaların dışarıdan istediği düz adlar (senaryo gibi zincirli). */
    public static List<String> ofSegments(List<Segment> segments) {
        Set<String> known = new HashSet<>();
        Set<String> inputs = new LinkedHashSet<>();
        for (Segment segment : segments) {
            addUnknown(segment.refs(), known, inputs);
            known.addAll(segment.produces());
        }
        return List.copyOf(inputs);
    }

    /** Takım: testler bağımsız, her test yalnızca dışarıdan gelen değişkenlerle başlar. */
    public static List<String> ofSuite(List<TestCaseResponse> testCases) {
        return collect(testCases, false);
    }

    /**
     * Gerekli olup değeri olmayanlar. Boş ya da yalnızca boşluk olan değer de girilmemiş sayılır.
     *
     * @param values çalıştırmada kullanılacak değerler (varsayılanlar + girilenler, birleşmiş hali)
     */
    public static List<String> missing(List<String> inputs, Map<String, String> values) {
        return inputs.stream()
                .filter(name -> values.get(name) == null || values.get(name).isBlank())
                .toList();
    }

    /**
     * Senaryo ve takım değişken sormadan (tek tıkla) çalışır: dışarıdan istenen her değişkenin varsayılanı kayıtta
     * olmalı. Sırlar (token, şifre) varsayılan olarak saklanamadığı için bu kurala girmez; onlar bir adımda
     * yanıttan çekilmeli ya da ortamın gizli değişkeni ({{secret.x}}) olmalı.
     *
     * @param what hata mesajındaki ad, ör. "Senaryonun"
     */
    public static void requireDefaults(List<String> inputs, Map<String, String> defaults, String what) {
        List<String> missing = missing(inputs, defaults).stream()
                .filter(name -> !Variables.isSecretName(name))
                .toList();
        if (!missing.isEmpty()) {
            throw new BadRequestException(what + " istediği değişkenlere varsayılan değer girin: " + String.join(", ", missing));
        }
    }

    private static List<String> collect(List<TestCaseResponse> testCases, boolean chained) {
        Set<String> known = new HashSet<>();
        // LinkedHashSet: tekrarsız ve eklenme sırasını koruyan küme; ekranda ilk geçtikleri sırayla görünürler.
        Set<String> inputs = new LinkedHashSet<>();
        for (TestCaseResponse testCase : testCases) {
            if (!chained) {
                known.clear();
            }
            TestRefs refs = refsOf(testCase);
            addUnknown(refs.request(), known, inputs);
            testCase.extractions().stream().map(Extraction::variable).forEach(known::add);
            addUnknown(refs.assertions(), known, inputs);
        }
        return List.copyOf(inputs);
    }

    // Yalnızca düz adlar dışarıdan istenir; diğer kapsamların değeri başka yerden gelir (sınıf açıklaması).
    private static void addUnknown(List<VariableRef> refs, Set<String> known, Set<String> inputs) {
        refs.stream()
                .filter(ref -> ref.kind() == VariableRef.Kind.PLAIN)
                .map(VariableRef::name)
                .filter(name -> !known.contains(name))
                .forEach(inputs::add);
    }
}
