package com.demir.testhub.scenario;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.expression.Expression;
import com.demir.testhub.expression.ExpressionException;
import com.demir.testhub.outbound.RetryPolicy;
import com.demir.testhub.scenario.ScenarioService.RunStep;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.testrun.TestRunner;
import com.demir.testhub.variable.Placeholders;
import com.demir.testhub.variable.VariableRef;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Adım türlerinin kayıt kuralları (V20, V22). Her tür yalnızca kendi alanlarını kullanır; diğerleri yok sayılır
 * (ekranda tür değiştirilince eski alanlar gönderilse de sorun çıkmasın):
 *
 *   REQUEST       test zorunlu
 *   DELAY         bekleme süresi 1 ms – 60 sn
 *   SET_VARIABLE  1–20 atama; her birinin adı değişken adı kuralına uyar, adımda tekildir; formülü geçerli
 *   POLL          test zorunlu (yöntemi GET/HEAD/OPTIONS, bkz. checkPollTests); bitme koşulu geçerli bir formül;
 *                 aralık 1–60 sn; en uzun süre aralıktan kısa değil, en fazla 5 dk
 *
 * Koşul her türde isteğe bağlı; boşsa adım her zaman çalışır. Her tür temizlik adımı da olabilir (bkz. checkPhases).
 *
 * Girdi eşlemesi (Faz 7, bkz. StepInput) yalnızca test çalıştıran adımlarda; diğerlerinde yok sayılır. Adı değişken
 * adı kuralına uyar ve adımda tekildir; değeri boş olmayan bir şablondur. Testin o adı gerçekten kullandığı
 * ScenarioService.checkInputs'ta denetlenir (orada testin tam hali var).
 *
 * Koşul, sorgulama koşulu ve atama formüllerinde {{env.x}} / {{secret.x}} kullanılamaz: bu formüller senaryo
 * düzeyinde, bir ortama bağlı olmadan hesaplanır (bekleme ve atama hiçbir servise gitmez; test adımının koşulu
 * istek gönderilmeden önce, sorgulama koşulu yanıt geldikten sonra hesaplanır).
 */
final class StepRules {

    /** "Bekle" adımının en uzun süresi: 60 sn. Daha uzun ya da süresi belirsiz beklemeler için "Sorgula" adımı. */
    static final int MAX_DELAY_MS = 60_000;

    /**
     * Sorgula adımının sınırları. Aralık en az 1 sn: hedef DEV/TEST sistemini saniyede birden fazla sorguyla
     * yormamak için. En uzun süre 5 dk: daha uzun süren bir işlem senaryoyla değil, ayrı bir zamanlanmış
     * çalıştırmayla izlenmeli (senaryonun tamamının süre sınırı da 10 dk).
     */
    static final int MIN_POLL_INTERVAL_MS = 1_000;
    static final int MAX_POLL_INTERVAL_MS = 60_000;
    static final int MAX_POLL_TIMEOUT_MS = 300_000;

    /** Girdi değerinin en uzun hali. */
    static final int MAX_INPUT_VALUE_LENGTH = 1000;

    /** Atanan değişkenin adının en uzun hali (adım anahtarıyla aynı). */
    static final int MAX_NAME_LENGTH = 64;

    /** Test adımının otomatik çıktısı: yanıtın HTTP durum kodu, {{steps.anahtar.httpStatus}}. */
    static final String HTTP_STATUS = TestRunner.HTTP_STATUS;

    private StepRules() {
    }

    /**
     * İstekteki adımı denetleyip kaydedilecek hale getirir.
     *
     * @param key      adımın (denetlenmiş ya da üretilmiş) anahtarı
     * @param position 1'den başlayan sıra; hata mesajında "3. adım" diye geçer
     */
    static ScenarioStep normalize(ScenarioRequest.StepRequest request, String key, int position) {
        String where = position + ". adım";
        String name = blankToNull(request.name());
        String condition = blankToNull(request.condition());
        if (condition != null) {
            checkFormula(condition, where + ", koşul");
        }
        return switch (request.type()) {
            case REQUEST -> {
                if (request.testCaseId() == null) {
                    throw new BadRequestException(where + ": test seçilmeli");
                }
                yield new ScenarioStep(request.testCaseId(), key, StepType.REQUEST, request.phase(), name, condition, null, null,
                        null, null, null, inputs(request.inputs(), where));
            }
            case DELAY -> {
                Integer delayMs = request.delayMs();
                if (delayMs == null || delayMs < 1 || delayMs > MAX_DELAY_MS) {
                    throw new BadRequestException(where + ": bekleme süresi 1 ile " + MAX_DELAY_MS
                            + " ms (60 sn) arasında olmalı");
                }
                yield new ScenarioStep(null, key, StepType.DELAY, request.phase(), name, condition, delayMs, null, null, null, null,
                        null);
            }
            case SET_VARIABLE -> new ScenarioStep(null, key, StepType.SET_VARIABLE, request.phase(), name, condition, null,
                    assignments(request.assignments(), where), null, null, null, null);
            case POLL -> poll(request, key, name, condition, where);
        };
    }

    private static ScenarioStep poll(ScenarioRequest.StepRequest request, String key, String name, String condition,
                                     String where) {
        if (request.testCaseId() == null) {
            throw new BadRequestException(where + ": test seçilmeli");
        }
        String until = blankToNull(request.untilCondition());
        if (until == null) {
            throw new BadRequestException(where + ": sorgulamanın bitme koşulu yazılmalı, ör. {{steps." + key
                    + ".status}} == 'COMPLETED'");
        }
        checkFormula(until, where + ", sorgulama koşulu");
        Integer interval = request.pollIntervalMs();
        if (interval == null || interval < MIN_POLL_INTERVAL_MS || interval > MAX_POLL_INTERVAL_MS) {
            throw new BadRequestException(where + ": sorgulama aralığı 1 ile 60 sn arasında olmalı");
        }
        Integer timeout = request.pollTimeoutMs();
        if (timeout == null || timeout < interval || timeout > MAX_POLL_TIMEOUT_MS) {
            throw new BadRequestException(where + ": en uzun sorgulama süresi aralıktan (" + interval
                    + " ms) kısa olamaz ve en fazla 5 dk (" + MAX_POLL_TIMEOUT_MS + " ms) olabilir");
        }
        return new ScenarioStep(request.testCaseId(), key, StepType.POLL, request.phase(), name, condition, null, null, until,
                interval, timeout, inputs(request.inputs(), where));
    }

    /**
     * Girdi eşlemelerini denetler; boşsa null (veritabanında NULL). Değerde {{env.x}} / {{secret.x}} olamaz: ortam
     * değişkeni testin kendisinde kullanılır, eşleme senaryo düzeyindeki değerleri (veri seti, önceki adımlar,
     * varsayılanlar) teste bağlamak içindir.
     */
    private static List<StepInput> inputs(List<StepInput> requested, String where) {
        if (requested == null || requested.isEmpty()) {
            return null;
        }
        Set<String> names = new HashSet<>();
        List<StepInput> result = new ArrayList<>();
        for (StepInput input : requested) {
            String name = blankToNull(input.name());
            if (name == null || name.length() > MAX_NAME_LENGTH || !Variables.NAME.matcher(name).matches()) {
                throw new BadRequestException(where + ": geçersiz girdi adı '" + input.name()
                        + "' (testin kullandığı düz değişken adı olmalı, ör. hesapNo)");
            }
            if (!names.add(name)) {
                throw new BadRequestException(where + ": '" + name + "' girdisi iki kez eşlenmiş");
            }
            String value = blankToNull(input.value());
            if (value == null) {
                throw new BadRequestException(where + ": '" + name + "' girdisinin değeri boş. Bir değişken seçin "
                        + "ya da sabit bir değer yazın.");
            }
            if (value.length() > MAX_INPUT_VALUE_LENGTH) {
                throw new BadRequestException(where + ": '" + name + "' girdisinin değeri en fazla "
                        + MAX_INPUT_VALUE_LENGTH + " karakter olabilir");
            }
            String field = where + ", " + name + " girdisi";
            Variables.checkPlaceholders(value, field);
            rejectEnvironmentRefs(value, field, "Ortam değişkenleri testin kendisinde kullanılır; girdi eşlemesi "
                    + "veri seti, önceki adımlar ve varsayılan değişkenler içindir.");
            result.add(new StepInput(name, value));
        }
        return List.copyOf(result);
    }

    /** Adımın girdi değerlerindeki başvurular; girdi yoksa boş. */
    static List<VariableRef> inputRefs(ScenarioStep step) {
        return step.inputList().stream().flatMap(i -> Placeholders.refsIn(i.value()).stream()).toList();
    }

    /**
     * Bölümlerin sırası: önce ana adımlar, sonra temizlik adımları (V23). Senaryo da bu sırayla çalıştırır; araya
     * karışmış bir liste kaydedilseydi ekranda göründüğünden farklı bir sırayla çalışırdı. Ayrıca en az bir ANA test
     * adımı olmalı: bekleme ve atama adımları tek başına bir şey test etmez, temizlik de senaryonun asıl işi değil.
     */
    static void checkPhases(List<ScenarioRequest.StepRequest> steps) {
        boolean cleanupSeen = false;
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).phase() == StepPhase.CLEANUP) {
                cleanupSeen = true;
            } else if (cleanupSeen) {
                throw new BadRequestException((i + 1) + ". adım ana bir adım ama temizlik adımlarından sonra geliyor. "
                        + "Temizlik adımları senaryonun en sonunda olmalı.");
            }
        }
        if (steps.stream().noneMatch(s -> s.phase() == StepPhase.MAIN && s.type().runsTest())) {
            throw new BadRequestException("Senaryoda en az bir test (istek) adımı olmalı"
                    + (cleanupSeen ? " (temizlik adımları sayılmaz)" : ""));
        }
    }

    /**
     * Sorgula adımlarının testleri veriyi değiştirmeyen (GET/HEAD/OPTIONS) istekler mi? Sorgu tekrar tekrar
     * gönderilir; POST olsaydı her sorguda yeni bir ödeme oluşurdu. Kaydederken ve çalıştırmadan önce denetlenir
     * (test sonradan değiştirilmiş olabilir; TestCaseService bunu da engeller ama burada da bakılır).
     */
    static void checkPollTests(List<RunStep> steps) {
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            RunStep step = steps.get(i);
            if (step.type() == StepType.POLL && !RetryPolicy.isSafe(step.testCase().method())) {
                problems.add((i + 1) + ". adım ('" + step.displayName() + "'): testi " + step.testCase().method()
                        + " isteği gönderiyor.");
            }
        }
        if (!problems.isEmpty()) {
            throw new BadRequestException(String.join(" ", problems) + " Sorgula adımı yalnızca GET, HEAD ve OPTIONS "
                    + "testleriyle kullanılabilir: istek tekrar tekrar gönderilir, veriyi değiştiren bir istek her "
                    + "seferinde işlemi yeniden yapardı.");
        }
    }

    private static List<Assignment> assignments(List<Assignment> requested, String where) {
        if (requested == null || requested.isEmpty()) {
            throw new BadRequestException(where + ": en az bir değişken atanmalı");
        }
        Set<String> names = new HashSet<>();
        List<Assignment> result = new ArrayList<>();
        for (Assignment assignment : requested) {
            String name = blankToNull(assignment.name());
            if (name == null || name.length() > MAX_NAME_LENGTH || !Variables.NAME.matcher(name).matches()) {
                throw new BadRequestException(where + ": geçersiz değişken adı '" + assignment.name()
                        + "' (harf ya da _ ile başlamalı; harf, rakam ve _ içerebilir; en fazla "
                        + MAX_NAME_LENGTH + " karakter)");
            }
            if (!names.add(name)) {
                throw new BadRequestException(where + ": '" + name + "' iki kez atanmış");
            }
            String formula = blankToNull(assignment.formula());
            if (formula == null) {
                throw new BadRequestException(where + ": '" + name + "' için formül yazılmalı");
            }
            checkFormula(formula, where + ", " + name);
            result.add(new Assignment(name, formula));
        }
        return List.copyOf(result);
    }

    /** Formülün yazımı doğru mu, ortamı gerektiren bir değişken kullanıyor mu? Sorun varsa 400. */
    private static void checkFormula(String formula, String where) {
        try {
            Expression.parse(formula);
        } catch (ExpressionException e) {
            throw new BadRequestException(where + ": " + e.getMessage());
        }
        rejectEnvironmentRefs(formula, where, "Ortam değişkenleri yalnızca testin isteğinde ve doğrulamalarında "
                + "kullanılabilir.");
    }

    private static void rejectEnvironmentRefs(String text, String where, String why) {
        Placeholders.refsIn(text).stream()
                .filter(ref -> ref.kind() == VariableRef.Kind.ENV || ref.kind() == VariableRef.Kind.SECRET)
                .findFirst()
                .ifPresent(ref -> {
                    throw new BadRequestException(where + ": {{" + ref.raw() + "}} burada kullanılamaz. " + why);
                });
    }

    /** Adımın koşulundaki başvurular; koşul yoksa boş. */
    static List<VariableRef> conditionRefs(ScenarioStep step) {
        return Placeholders.refsIn(step.condition());
    }

    /** Sorgula adımının bitme koşulundaki başvurular; diğer türlerde boş. */
    static List<VariableRef> untilRefs(ScenarioStep step) {
        return Placeholders.refsIn(step.untilCondition());
    }

    /** Anahtar boş bırakılınca öneri üretilecek ad: verilen ad, yoksa testin adı / türün adı. */
    static String keySource(ScenarioRequest.StepRequest request, String testName) {
        String name = blankToNull(request.name());
        if (request.type().runsTest()) {
            // Test seçilmemişse ad yok; adım zaten normalize()'da 400 ile reddedilecek.
            return testName != null ? testName : "step";
        }
        return name != null ? name : typeLabel(request.type());
    }

    /** Türün ekrandaki adı; adsız bekleme/atama adımlarında görünen ad olarak da kullanılır. */
    static String typeLabel(StepType type) {
        return switch (type) {
            case REQUEST -> "İstek";
            case DELAY -> "Bekle";
            case SET_VARIABLE -> "Değişken ata";
            case POLL -> "Sorgula";
        };
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
