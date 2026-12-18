package com.demir.testhub.variable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Bir çalıştırmanın (veri setinde: bir iterasyonun) değişkenleri, kapsamlarına göre ayrı ayrı. Mimari belgedeki
 * "Execution Context": tek bir global sözlük yerine her kapsamın kendi haritası.
 *
 * İzolasyon: her iterasyon kendi bağlamıyla çalışır (forIteration bir KOPYA üretir). Bir satırda çekilen token ya da
 * işlem numarası başka satıra geçmez; ileride iterasyonlar paralel çalışsa da birbirinin değerini ezmez.
 *
 * Değiştirilebilir (mutable) bir nesne: adımlar çalıştıkça yanıttan çekilen değerler eklenir (put, putStep).
 * Bu yüzden iş parçacıkları (thread) arasında paylaşılmaz; her çalıştırma kendininkini kurar.
 */
public final class VariableContext {

    private final Map<String, TypedValue> vars;
    private final Map<String, TypedValue> data;
    private final Map<String, Map<String, TypedValue>> steps;
    // Ortam id → değişkenleri. Çok projeli senaryoda her adım KENDİ ortamının değerlerini görür.
    private final Map<Long, EnvironmentValues> environments;
    private final RunInfo run;
    // O an çalışan adımın girdi eşlemeleri (Faz 7, bkz. scenario.StepInput): yalnızca o adım boyunca geçerli, düz
    // adlardan önce bakılır. Kopyalara geçmez; her adım kendininkini kurar (withStepInputs).
    private final Map<String, TypedValue> stepInputs = new LinkedHashMap<>();

    private VariableContext(Map<String, TypedValue> vars, Map<String, TypedValue> data,
                            Map<String, Map<String, TypedValue>> steps, Map<Long, EnvironmentValues> environments,
                            RunInfo run) {
        this.vars = vars;
        this.data = data;
        this.steps = steps;
        this.environments = environments;
        this.run = run;
    }

    /**
     * @param inputs       çalıştırırken girilenler + varsayılanlar, hepsi metin. "data.x" adları veri seti kapsamına,
     *                     "steps.adim.x" adları adım çıktısına yazılır: tek başına çalıştırılan bir test, normalde
     *                     senaryodan gelecek bu değerleri kullanıcıdan alabilsin. Diğerleri düz ad.
     * @param environments çalıştırmanın dokunduğu ortamların değişkenleri (ortam id → değerler)
     */
    public static VariableContext start(Map<String, String> inputs, Map<Long, EnvironmentValues> environments,
                                        RunInfo run) {
        VariableContext context = new VariableContext(new LinkedHashMap<>(), new LinkedHashMap<>(),
                new LinkedHashMap<>(), Map.copyOf(environments), run);
        inputs.forEach((name, value) -> {
            VariableRef ref = VariableRef.parse(name);
            switch (ref.kind()) {
                case DATA -> context.data.put(ref.name(), TypedValue.text(value));
                case STEP -> context.steps.computeIfAbsent(ref.stepKey(), k -> new LinkedHashMap<>())
                        .put(ref.name(), TypedValue.text(value));
                default -> context.vars.put(name, TypedValue.text(value));
            }
        });
        return context;
    }

    /** Veri setli senaryoda bir iterasyon: başlangıç değişkenlerinin KOPYASI + satırın (türlü) değerleri. */
    public VariableContext forIteration(Map<String, TypedValue> row, int iteration) {
        VariableContext context = copy(run.withIteration(iteration));
        context.data.putAll(row);
        return context;
    }

    /** Bağımsız bir kopya: takımda her test aynı başlangıç değerleriyle, diğerlerinden etkilenmeden çalışır. */
    public VariableContext copy() {
        return copy(run);
    }

    private VariableContext copy(RunInfo runInfo) {
        Map<String, Map<String, TypedValue>> stepsCopy = new LinkedHashMap<>();
        steps.forEach((key, outputs) -> stepsCopy.put(key, new LinkedHashMap<>(outputs)));
        return new VariableContext(new LinkedHashMap<>(vars), new LinkedHashMap<>(data), stepsCopy, environments,
                runInfo);
    }

    /**
     * Bir başvurunun değeri; yoksa null.
     *
     * @param environmentId başvuruyu kullanan adımın gittiği ortam ({{env.x}} ve {{secret.x}} oradan okunur).
     *                      null: ortamı olmayan bir yer (senaryoda koşul, "değişken ata" adımı); env/secret bulunmaz.
     */
    public TypedValue lookup(VariableRef ref, Long environmentId) {
        if (!ref.valid()) {
            return null;
        }
        // Map.copyOf ile kurulan harita null anahtarla sorulunca hata verir; bu yüzden null ayrıca ele alınıyor.
        EnvironmentValues environment = environmentId == null ? EnvironmentValues.EMPTY
                : environments.getOrDefault(environmentId, EnvironmentValues.EMPTY);
        return switch (ref.kind()) {
            case PLAIN -> stepInputs.containsKey(ref.name()) ? stepInputs.get(ref.name()) : vars.get(ref.name());
            case DATA -> data.get(ref.name());
            case STEP -> steps.getOrDefault(ref.stepKey(), Map.of()).get(ref.name());
            case ENV -> textOrNull(environment.plain().get(ref.name()));
            case SECRET -> textOrNull(environment.secrets().get(ref.name()));
            case RUN -> run.value(ref.name());
            case FUNCTION -> Functions.call(ref.name(), ref.args());
            case LEGACY -> Functions.legacy(ref.raw());
            case INVALID -> null;
        };
    }

    /** Yanıttan çekilen değişken (düz ad): bu adımın doğrulamalarında ve sonraki adımlarda {{ad}} ile kullanılır. */
    public void put(String name, TypedValue value) {
        vars.put(name, value);
        // Test aynı adı yanıttan çektiyse artık çekilen değer geçerli (doğrulamalar yanıttakini görsün).
        stepInputs.remove(name);
    }

    /**
     * Bir adımı, girdi eşlemeleriyle çalıştırır: inputs yalnızca action sürerken {{ad}} olarak görünür, sonra
     * kaldırılır (hata olsa da: finally). Sonraki adımlar bu değerleri görmez.
     *
     * Supplier: "değer üreten fonksiyon" (Java'nın hazır arayüzü); burada adımın kendisi.
     */
    public <T> T withStepInputs(Map<String, TypedValue> inputs, Supplier<T> action) {
        stepInputs.clear();
        stepInputs.putAll(inputs);
        try {
            return action.get();
        } finally {
            stepInputs.clear();
        }
    }

    /** Bir adımın çektiği değişkenler: sonraki adımlarda {{steps.anahtar.ad}} ile kullanılır. */
    public void putStep(String key, Map<String, TypedValue> outputs) {
        steps.put(key, new LinkedHashMap<>(outputs));
    }

    /**
     * Maskelenmesi gereken değerler: adı sır gibi olan düz ve adım değişkenleri ({{accessToken}},
     * {{steps.login.accessToken}}) ve ortamların tüm gizli değerleri ({{secret.x}}). Bu değerler istek/yanıt
     * metninde, doğrulama sonuçlarında ve geçmişte "****" olarak görünür.
     */
    public List<String> secretValues() {
        List<String> values = new ArrayList<>();
        vars.forEach((name, value) -> {
            if (SecretNames.isSecret(name)) {
                values.add(value.text());
            }
        });
        stepInputs.forEach((name, value) -> {
            if (SecretNames.isSecret(name)) {
                values.add(value.text());
            }
        });
        steps.forEach((key, outputs) -> outputs.forEach((name, value) -> {
            if (SecretNames.isSecret(VariableRef.STEPS + "." + key + "." + name)) {
                values.add(value.text());
            }
        }));
        // Yalnızca bu adımın ortamının değil, çalıştırmadaki TÜM ortamların gizli değerleri: bir adım başka
        // ortamın şifresini yanıtında geri yansıtırsa (echo) o da görünmesin.
        environments.values().forEach(environment -> values.addAll(environment.secrets().values()));
        return values;
    }

    private static TypedValue textOrNull(String value) {
        return value == null ? null : TypedValue.text(value);
    }
}
