package com.demir.testhub.testrun;

import com.demir.testhub.dataset.DatasetRows;
import com.demir.testhub.environment.EnvironmentSnapshot;
import com.demir.testhub.environment.ProjectEnvironment;
import com.demir.testhub.execution.SecretMasker;
import com.demir.testhub.testcase.InputVariables;
import com.demir.testhub.testcase.TestCaseResponse;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.variable.EnvironmentValues;
import com.demir.testhub.variable.VariableRef;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Çalıştırmanın anlık görüntüsü (Faz 5a, V24): motorun bu çalıştırmada kullandığı tanımların değişmez kopyası.
 * Geçmişte sonucun yanında saklanır (run_snapshot). Senaryo, test ya da veri seti sonradan değişse de
 * "bu çalıştırma neyle çalıştı?" sorusunun cevabı kalır.
 *
 * Kural: kopya, motorun ÇALIŞTIRACAĞI nesnelerin kendisinden kurulur; veritabanından ikinci kez okunmaz.
 * Böylece saklanan ile çalışan arasında fark olamaz: çalıştırma sürerken biri testi değiştirse bile kopya,
 * motorun elindekini gösterir. Çalıştırma servisleri (TestRunService, ScenarioRunService, SuiteRunService) kopyayı
 * doğrulamalar geçtikten sonra, ilk istek gönderilmeden önce kurar.
 *
 * Sırlar: ortamın gizli değişkenleri ve kimlik bilgisi yalnızca adı / maskeli özetiyle yer alır (bkz.
 * EnvironmentSnapshot); adı token/şifre gibi olan başlangıç değişkenlerinin değeri "****" yazılır.
 *
 * JSON'a çevrilip saklanır. Haritaların anahtarı id: tanımlar iki çalıştırma arasında karşılaştırılırken araya bir
 * test eklenmesi yalnızca "eklendi" farkı versin, sonraki testlerin hepsi kaymış görünmesin.
 *
 * @param formatVersion kopyanın biçim sürümü. İleride alanlar değişirse eski kopyalar bu numarayla ayırt edilir.
 * @param definition    senaryonun ya da takımın tanımı (scenario.ScenarioDefinition / suite.SuiteDefinition);
 *                      tek test çalıştırmasında null (testin kendisi testCases'te)
 * @param testCases     çalıştırılan testlerin tam hali, test id'sine göre (aynı test iki adımda geçse de bir kez)
 * @param dataset       senaryoya bağlı veri seti, sütun türleri ve satırlarıyla; yoksa null
 * @param environments  proje id'sine göre seçilen ortam
 * @param variables     başlangıç değişkenleri (varsayılanlar + çalıştırırken girilenler), ada göre sıralı
 */
public record RunSnapshot(
        int formatVersion,
        Object definition,
        Map<Long, TestCaseResponse> testCases,
        DatasetRows dataset,
        Map<Long, EnvironmentSnapshot> environments,
        Map<String, String> variables
) {

    public static final int FORMAT_VERSION = 1;

    /**
     * @param testCases         çalıştırılacak testler, sırasıyla (tekrar edenler bir kez yazılır)
     * @param environments      seçilen ortamlar
     * @param environmentValues ortam id'sine göre, motora verilen ortam değişkenleri
     * @param variables         motorun başlayacağı değişkenler
     */
    public static RunSnapshot of(Object definition, List<TestCaseResponse> testCases, DatasetRows dataset,
                                 Collection<ProjectEnvironment> environments,
                                 Map<Long, EnvironmentValues> environmentValues, Map<String, String> variables) {
        Map<Long, TestCaseResponse> tests = new LinkedHashMap<>();
        testCases.forEach(testCase -> tests.putIfAbsent(testCase.id(), testCase));

        Map<Long, List<VariableRef>> refs = InputVariables.environmentRefs(testCases);
        Map<Long, EnvironmentSnapshot> selected = new LinkedHashMap<>();
        for (ProjectEnvironment environment : environments) {
            selected.put(environment.projectId(), EnvironmentSnapshot.of(environment,
                    environmentValues.getOrDefault(environment.environmentId(), EnvironmentValues.EMPTY),
                    refs.getOrDefault(environment.projectId(), List.of())));
        }

        // TreeMap: ada göre sıralı. Girilen sıra iki çalıştırmada farklı olabilir; sıra farkı "değişti" sayılmasın.
        Map<String, String> shown = new TreeMap<>();
        variables.forEach((name, value) -> shown.put(name, Variables.isSecretName(name) ? SecretMasker.MASK : value));
        return new RunSnapshot(FORMAT_VERSION, definition, tests, dataset, selected, shown);
    }
}
