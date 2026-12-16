package com.demir.testhub.testcase;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.QueryParam;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bir senaryonun ya da takımın DIŞARIDAN istediği değişkenleri bulur: çalıştırmadan önce "musteriNo girilmeli"
 * diyebilmek için.
 *
 * Testleri TestRunner'ın çalıştırdığı sırayla gezer ve "şu ana kadar bilinen" değişkenleri tutar:
 * 1. Testin isteğinde (path parametresi, query, başlık, gövde) geçen ad henüz bilinmiyorsa dışarıdan gelmeli.
 * 2. Test çalışınca yanıttan çektiği değişkenler (extraction) bilinir hale gelir.
 * 3. Doğrulamaların beklenen değerleri, aynı testin çektikleri de dahil bilinenleri kullanabilir.
 *
 * Senaryoda bilinenler adımdan adıma TAŞINIR (önceki adımın çektiği token sonraki adımda bilinir).
 * Takımda testler bağımsızdır: her test yalnızca dışarıdan gelenlerle başlar, bir testin çektiği diğerine geçmez.
 *
 * {{$uuid}} gibi hazır değişkenler ($ ile başlar) sayılmaz: değerlerini sistem üretir.
 * {{data.amount}} gibi veri seti değişkenleri de sayılmaz: değerleri veri setinin satırından gelir
 * (bkz. dataColumns).
 */
public final class InputVariables {

    private InputVariables() {
    }

    /**
     * Testlerin {{data.x}} ile başvurduğu veri seti sütunları, ilk geçtikleri sırayla: ["amount", "currency"].
     * Senaryoya bağlı veri setinde bu sütunların hepsi olmalı.
     */
    public static List<String> dataColumns(List<TestCaseResponse> testCases) {
        Set<String> columns = new LinkedHashSet<>();
        for (TestCaseResponse testCase : testCases) {
            Set<String> names = new LinkedHashSet<>(requestNames(testCase));
            testCase.assertions().forEach(a -> names.addAll(Variables.namesIn(a.expected())));
            names.stream().filter(Variables::isDataName).map(Variables::dataColumn).forEach(columns::add);
        }
        return List.copyOf(columns);
    }

    /** Senaryo: adımlar birbirine bağlı, çekilen değişkenler sonraki adımlara geçer. */
    public static List<String> ofScenario(List<TestCaseResponse> steps) {
        return collect(steps, true);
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
     * yanıttan çekilmeli.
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
            addUnknown(requestNames(testCase), known, inputs);
            testCase.extractions().stream().map(Extraction::variable).forEach(known::add);
            for (Assertion assertion : testCase.assertions()) {
                addUnknown(Variables.namesIn(assertion.expected()), known, inputs);
            }
        }
        return List.copyOf(inputs);
    }

    private static Set<String> requestNames(TestCaseResponse testCase) {
        Set<String> names = new LinkedHashSet<>();
        testCase.pathParams().values().forEach(v -> names.addAll(Variables.namesIn(v)));
        testCase.queryParams().stream().map(QueryParam::value).forEach(v -> names.addAll(Variables.namesIn(v)));
        testCase.headers().stream().map(HttpHeader::value).forEach(v -> names.addAll(Variables.namesIn(v)));
        names.addAll(Variables.namesIn(testCase.body()));
        return names;
    }

    private static void addUnknown(Set<String> names, Set<String> known, Set<String> inputs) {
        names.stream()
                .filter(name -> !name.startsWith("$"))
                .filter(name -> !Variables.isDataName(name))
                .filter(name -> !known.contains(name))
                .forEach(inputs::add);
    }
}
