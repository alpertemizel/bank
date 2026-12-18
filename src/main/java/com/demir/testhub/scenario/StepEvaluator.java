package com.demir.testhub.scenario;

import com.demir.testhub.execution.SecretMasker;
import com.demir.testhub.expression.Expression;
import com.demir.testhub.expression.ExpressionException;
import com.demir.testhub.scenario.ScenarioRunResponse.AssignedVariable;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.variable.TemplateResolver;
import com.demir.testhub.variable.TypedValue;
import com.demir.testhub.variable.VariableContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Senaryo adımlarının HTTP isteği göndermeyen hesapları (Faz 3b): adımın KOŞULU ve "değişken ata" adımının
 * ATAMALARI. İkisi de formüldür (bkz. expression.Expression) ve senaryonun değişken bağlamından okur.
 *
 * Ortam yok: {{env.x}} / {{secret.x}} burada kullanılamaz (StepRules kaydederken reddeder); bağlama ortam id'si
 * olarak null verilir.
 *
 * Ekrana ve geçmişe giden her metin (formülün değerleri yazılmış hali, sonuç, hata mesajı) MASKELENİR: formül
 * {{accessToken}} gibi bir sır kullanmış olabilir.
 */
final class StepEvaluator {

    // Ekrana dönen hesap/sonuç metinlerinin üst sınırı (TestRunner ile aynı).
    private static final int MAX_SHOWN_LENGTH = 500;

    private StepEvaluator() {
    }

    /**
     * Koşulun sonucu.
     *
     * @param holds true: adım çalışır; false: atlanır
     * @param shown  koşul ve değerleri yazılmış hali, maskeli ("{{data.tip}} == 'EFT' → FAST == 'EFT'")
     * @param values yalnızca değerleri yazılmış hali, maskeli ("FAST == 'EFT'"); sorgula adımı her sorguda bunu
     *               gösterir (formülün kendisi her satırda tekrar etmesin)
     * @param error  null değilse koşul hesaplanamadı; holds o zaman anlamsız. Adımın koşulunda adım KALIR; sorgula
     *               adımının bitme koşulunda "henüz değil" sayılır (bkz. StepPoller)
     */
    record Condition(boolean holds, String shown, String values, String error) {
    }

    static Condition condition(String formula, VariableContext context) {
        SecretMasker masker = masker(context);
        TemplateResolver.Lookup once = TemplateResolver.readOnce(ref -> context.lookup(ref, null));
        String calculation = TemplateResolver.resolveText(formula, once, new HashSet<>());
        // Formülde değişken yoksa değerleri yazılmış hali kendisiyle aynı; iki kez gösterme.
        String shown = shorten(masker.maskText(calculation.equals(formula) ? formula : formula + " → " + calculation));
        String values = shorten(masker.maskText(calculation));
        try {
            TypedValue result = Expression.parse(formula).evaluate(once);
            // Koşul doğru ya da yanlış olmalı. "true"/"false" metni de kabul (CSV'den gelen "true" gibi);
            // sayı ya da başka metin bir yazım hatasıdır (ör. == yerine - yazılmış): sessizce "yanlış" sayılmaz.
            if (result.type() == TypedValue.ValueType.BOOLEAN
                    || (result.type() == TypedValue.ValueType.TEXT
                    && (result.text().equals("true") || result.text().equals("false")))) {
                return new Condition(result.text().equals("true"), shown, values, null);
            }
            return new Condition(false, shown, values, "Koşul doğru ya da yanlış (true/false) sonuç vermeli; sonuç: "
                    + shorten(masker.maskText(result.text())) + ". Karşılaştırma için ==, !=, <, > kullanın.");
        } catch (ExpressionException e) {
            return new Condition(false, shown, values, shorten(masker.maskText(e.getMessage())));
        }
    }

    /**
     * Atamaların sonucu.
     *
     * @param variables ekranda gösterilecek atamalar (hata olduysa hatalı olan dahil, sonrakiler hariç)
     * @param outputs   atanan değerler, türleriyle, MASKESİZ: adımın çıktısı ({{steps.anahtar.ad}})
     * @param error     null değilse bir atama hesaplanamadı (adım KALIR, senaryo durur)
     */
    record Assigned(List<AssignedVariable> variables, Map<String, TypedValue> outputs, String error) {
    }

    /**
     * Atamaları SIRAYLA hesaplar ve her sonucu hemen bağlama düz ad olarak yazar ({{ad}}): sonraki atama öncekinin
     * sonucunu kullanabilir (fark = {{beklenen}} - {{gercek}}). Adımın çıktısı ({{steps.anahtar.ad}}) olarak
     * yazmak çağıranın işi.
     */
    static Assigned assign(List<Assignment> assignments, VariableContext context) {
        List<AssignedVariable> shownVariables = new ArrayList<>();
        Map<String, TypedValue> outputs = new LinkedHashMap<>();
        for (Assignment assignment : assignments) {
            // Maskeleyici her atamada yeniden kurulur: bir önceki atama sır adlı bir değişkene yazdıysa
            // ({{token}} gibi) onun değeri de maskelensin.
            SecretMasker masker = masker(context);
            // Her atama kendi "bir kez oku"suyla: önceki atamanın yeni yazdığı değeri görsün.
            TemplateResolver.Lookup once = TemplateResolver.readOnce(ref -> context.lookup(ref, null));
            String calculation = shorten(masker.maskText(
                    TemplateResolver.resolveText(assignment.formula(), once, new HashSet<>())));
            try {
                TypedValue value = Expression.parse(assignment.formula()).evaluate(once);
                context.put(assignment.name(), value);
                outputs.put(assignment.name(), value);
                shownVariables.add(new AssignedVariable(assignment.name(), assignment.formula(), calculation,
                        display(assignment.name(), value, masker(context)), null));
            } catch (ExpressionException e) {
                String error = shorten(masker.maskText(e.getMessage()));
                shownVariables.add(new AssignedVariable(assignment.name(), assignment.formula(), calculation, null,
                        error));
                return new Assigned(shownVariables, outputs, assignment.name() + ": " + error);
            }
        }
        return new Assigned(shownVariables, outputs, null);
    }

    /**
     * Adımın girdi eşlemelerinin (Faz 7) hesaplanmış hali.
     *
     * @param shown  ekranda gösterilecek girdiler (maskeli); hata olduysa hatalı olan dahil
     * @param values girdilerin değerleri, türleriyle, MASKESİZ: adım çalışırken {{ad}} olarak kullanılır
     * @param error  null değilse bir girdi hesaplanamadı (tanımsız değişken); adım çalıştırılmaz, KALIR
     */
    record Inputs(List<AssignedVariable> shown, Map<String, TypedValue> values, String error) {

        /** Sonuçta gösterilecek liste; girdi yoksa null (eski sonuçlarla aynı görünsün). */
        List<AssignedVariable> shownOrNull() {
            return shown.isEmpty() ? null : shown;
        }
    }

    /**
     * Girdi şablonlarını o anki değişkenlerle doldurur ("{{steps.hesaplar.accountId}}" → "ACC-1001"). Tek başına
     * bir değişken olan şablon değerin türünü korur (sayı sayı kalır; JSON gövdede tırnaksız yazılır).
     */
    static Inputs inputs(List<StepInput> inputs, VariableContext context) {
        List<AssignedVariable> shown = new ArrayList<>();
        Map<String, TypedValue> values = new LinkedHashMap<>();
        SecretMasker masker = masker(context);
        for (StepInput input : inputs) {
            Set<String> missing = new LinkedHashSet<>();
            TypedValue value = TemplateResolver.resolveValue(input.value(), ref -> context.lookup(ref, null), missing);
            if (!missing.isEmpty()) {
                String error = "tanımsız değişken: " + String.join(", ", missing);
                shown.add(new AssignedVariable(input.name(), input.value(), null, null, error));
                return new Inputs(shown, values, input.name() + ": " + error);
            }
            values.put(input.name(), value);
            shown.add(new AssignedVariable(input.name(), input.value(), null, display(input.name(), value, masker), null));
        }
        return new Inputs(shown, values, null);
    }

    // Bağlamdaki sırlar (sır adlı değişkenler, adım çıktıları, ortamların gizli değerleri) ile kurulan maskeleyici.
    private static SecretMasker masker(VariableContext context) {
        return new SecretMasker(null, context.secretValues());
    }

    private static String display(String name, TypedValue value, SecretMasker masker) {
        return Variables.isSecretName(name) ? SecretMasker.MASK : shorten(masker.maskText(value.text()));
    }

    private static String shorten(String value) {
        if (value == null || value.length() <= MAX_SHOWN_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_SHOWN_LENGTH) + "… (" + value.length() + " karakter)";
    }
}
