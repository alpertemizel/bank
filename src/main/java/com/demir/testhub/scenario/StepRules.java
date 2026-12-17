package com.demir.testhub.scenario;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.expression.Expression;
import com.demir.testhub.expression.ExpressionException;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.testrun.TestRunner;
import com.demir.testhub.variable.Placeholders;
import com.demir.testhub.variable.VariableRef;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Adım türlerinin kayıt kuralları (V20). Her tür yalnızca kendi alanlarını kullanır; diğerleri yok sayılır
 * (ekranda tür değiştirilince eski alanlar gönderilse de sorun çıkmasın):
 *
 *   REQUEST       test zorunlu
 *   DELAY         bekleme süresi 1 ms – 60 sn
 *   SET_VARIABLE  1–20 atama; her birinin adı değişken adı kuralına uyar, adımda tekildir; formülü geçerli
 *
 * Koşul her türde isteğe bağlı; boşsa adım her zaman çalışır.
 *
 * Koşul ve atama formüllerinde {{env.x}} / {{secret.x}} kullanılamaz: bu adımların bir ortamı yok (bekleme ve
 * atama hiçbir servise gitmez; test adımının koşulu ise istek gönderilmeden önce, senaryo düzeyinde hesaplanır).
 */
final class StepRules {

    /** "Bekle" adımının en uzun süresi: 60 sn. Daha uzun beklemeler için Faz 4'te "Poll Until" gelecek. */
    static final int MAX_DELAY_MS = 60_000;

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
                yield new ScenarioStep(request.testCaseId(), key, StepType.REQUEST, name, condition, null, null);
            }
            case DELAY -> {
                Integer delayMs = request.delayMs();
                if (delayMs == null || delayMs < 1 || delayMs > MAX_DELAY_MS) {
                    throw new BadRequestException(where + ": bekleme süresi 1 ile " + MAX_DELAY_MS
                            + " ms (60 sn) arasında olmalı");
                }
                yield new ScenarioStep(null, key, StepType.DELAY, name, condition, delayMs, null);
            }
            case SET_VARIABLE -> new ScenarioStep(null, key, StepType.SET_VARIABLE, name, condition, null,
                    assignments(request.assignments(), where));
        };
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
        Placeholders.refsIn(formula).stream()
                .filter(ref -> ref.kind() == VariableRef.Kind.ENV || ref.kind() == VariableRef.Kind.SECRET)
                .findFirst()
                .ifPresent(ref -> {
                    throw new BadRequestException(where + ": {{" + ref.raw() + "}} burada kullanılamaz. Ortam "
                            + "değişkenleri yalnızca testin isteğinde ve doğrulamalarında kullanılabilir.");
                });
    }

    /** Adımın koşulundaki başvurular; koşul yoksa boş. */
    static List<VariableRef> conditionRefs(ScenarioStep step) {
        return Placeholders.refsIn(step.condition());
    }

    /** Anahtar boş bırakılınca öneri üretilecek ad: verilen ad, yoksa testin adı / türün adı. */
    static String keySource(ScenarioRequest.StepRequest request, String testName) {
        String name = blankToNull(request.name());
        if (request.type() == StepType.REQUEST) {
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
        };
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
