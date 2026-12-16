package com.demir.testhub.environment;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.crypto.SecretCipher;
import com.demir.testhub.testcase.Variables;
import com.demir.testhub.variable.EnvironmentValues;
import com.demir.testhub.variable.VariableRef;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Ortam değişkenleri (V19): {{env.x}} ve {{secret.x}}.
 *
 * Kurallar:
 * - Ad, değişken adı kuralına uyar (harf ya da _ ile başlar; harf, rakam, _). Aynı ad iki kez olamaz (büyük/küçük
 *   harf farkı da sayılmaz).
 * - Gizli değer veritabanına yalnızca şifreli yazılır (SecretCipher) ve API'den hiç geri dönmez.
 * - Adı sır gibi olan (password, token, apiKey...) değişken gizli olmalı: düz değer ekranda açıkça görünürdü.
 * - Gizli değişken değersiz gönderilirse kayıtlı değeri korunur (ekran gizli değeri bilmediği için böyle gönderir).
 * - Denetim kaydına yalnızca adlar yazılır; değerler (gizli olmasa da) yazılmaz.
 */
@Service
@Transactional
public class EnvironmentVariableService {

    private static final int MAX_VALUE_LENGTH = 10_000;

    private final EnvironmentService environmentService;
    private final EnvironmentRepository environmentRepository;
    private final SecretCipher secretCipher;
    private final AuditService auditService;

    public EnvironmentVariableService(EnvironmentService environmentService,
                                      EnvironmentRepository environmentRepository, SecretCipher secretCipher,
                                      AuditService auditService) {
        this.environmentService = environmentService;
        this.environmentRepository = environmentRepository;
        this.secretCipher = secretCipher;
        this.auditService = auditService;
    }

    public EnvironmentResponse save(Long projectId, Long environmentId, EnvironmentVariablesRequest request) {
        Environment environment = environmentService.getEnvironment(projectId, environmentId);
        Map<String, EnvironmentVariable> existing = new HashMap<>();
        environment.getVariables().forEach(v -> existing.put(v.name(), v));

        List<EnvironmentVariable> variables = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<String> changedValues = new ArrayList<>();
        for (EnvironmentVariablesRequest.Item item : request.variables()) {
            String name = item.name().trim();
            checkName(name, item.secret(), seen);
            EnvironmentVariable old = existing.get(name);
            EnvironmentVariable variable = item.secret() ? secret(name, item.value(), old) : plain(name, item.value());
            if (old == null || old.secret() != variable.secret() || !old.value().equals(variable.value())) {
                changedValues.add(name);
            }
            variables.add(variable);
        }

        String changes = new Changes()
                .add("Değişkenler", labels(environment.getVariables()), labels(variables))
                // Yeni eklenenler zaten yukarıda görünüyor; burada yalnızca değeri değişen VAR OLAN değişkenler.
                .add("Değeri değişen", "", String.join(", ", changedValues.stream().filter(existing::containsKey).toList()))
                .summary();
        environment.setVariables(variables);
        auditService.record(projectId, AuditAction.UPDATE, AuditTargetType.ENVIRONMENT, environmentId,
                environment.getName(), changes);
        return EnvironmentResponse.from(environmentRepository.saveAndFlush(environment));
    }

    /**
     * Çalıştırma için: ortamların değişkenleri, gizli olanların şifresi çözülmüş. Testlerin kullandığı {{env.x}} ya
     * da {{secret.x}} seçilen ortamda tanımlı değilse 400: istek gönderilmeden, hangi ortamda neyin eksik olduğu
     * söylenir (yarıda "Tanımsız değişken" ile kalıp geçmişe başarısız kayıt düşmesindense).
     *
     * @param environmentIds proje id → seçilen ortamın id'si
     * @param refsByProject  proje → o projenin testlerinin env/secret başvuruları (InputVariables.environmentRefs)
     * @return ortam id → değerler
     */
    @Transactional(readOnly = true)
    public Map<Long, EnvironmentValues> valuesFor(Map<Long, Long> environmentIds,
                                                  Map<Long, List<VariableRef>> refsByProject) {
        Map<Long, Environment> environments = new HashMap<>();
        environmentRepository.findAllById(environmentIds.values()).forEach(e -> environments.put(e.getId(), e));
        Map<Long, EnvironmentValues> values = new LinkedHashMap<>();
        environments.values().forEach(e -> values.put(e.getId(), valuesOf(e)));

        List<String> problems = new ArrayList<>();
        environmentIds.forEach((projectId, environmentId) -> {
            Environment environment = environments.get(environmentId);
            EnvironmentValues environmentValues = values.getOrDefault(environmentId, EnvironmentValues.EMPTY);
            List<String> missing = refsByProject.getOrDefault(projectId, List.of()).stream()
                    .filter(ref -> !environmentValues.defines(ref))
                    .map(environmentValues::explainMissing)
                    .toList();
            if (!missing.isEmpty() && environment != null) {
                // Transaction içindeyiz: LAZY proje adı burada okunabilir.
                problems.add("'" + environment.getProject().getName() + "' API'sinin " + environment.getName()
                        + " ortamında tanımlı değil: " + String.join(", ", missing));
            }
        });
        if (!problems.isEmpty()) {
            throw new BadRequestException("Ortam değişkeni eksik. " + String.join(". ", problems)
                    + ". Ortamlar sekmesinden ekleyin.");
        }
        return values;
    }

    /** Çok projeli çalıştırma için kısa yol: proje → seçilen ortam haritasından. */
    @Transactional(readOnly = true)
    public Map<Long, EnvironmentValues> valuesFor(Collection<ProjectEnvironment> environments,
                                                  Map<Long, List<VariableRef>> refsByProject) {
        Map<Long, Long> ids = new LinkedHashMap<>();
        environments.forEach(e -> ids.put(e.projectId(), e.environmentId()));
        return valuesFor(ids, refsByProject);
    }

    private EnvironmentValues valuesOf(Environment environment) {
        Map<String, String> plain = new HashMap<>();
        Map<String, String> secrets = new HashMap<>();
        for (EnvironmentVariable variable : environment.getVariables()) {
            if (variable.secret()) {
                secrets.put(variable.name(), secretCipher.decrypt(variable.value()));
            } else {
                plain.put(variable.name(), variable.value());
            }
        }
        return new EnvironmentValues(plain, secrets);
    }

    private static void checkName(String name, boolean secret, Set<String> seen) {
        if (!Variables.NAME.matcher(name).matches()) {
            throw new BadRequestException("Geçersiz değişken adı: '" + name + "'. Harf ya da _ ile başlamalı; "
                    + "yalnızca İngilizce harf, rakam ve _ içermeli.");
        }
        // Locale.ROOT: büyük/küçük harf çevirisi dilden bağımsız olsun (Türkçede "I" → "ı" olur).
        if (!seen.add(name.toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("Aynı değişken iki kez var: " + name);
        }
        if (!secret && Variables.isSecretName(name)) {
            throw new BadRequestException("Adı sır gibi görünen değişken gizli olarak işaretlenmeli: " + name
                    + ". Gizli değişkenler şifreli saklanır ve {{secret." + name + "}} olarak kullanılır.");
        }
    }

    private static EnvironmentVariable plain(String name, String value) {
        String text = value == null ? "" : value;
        checkLength(name, text);
        return new EnvironmentVariable(name, false, text);
    }

    private EnvironmentVariable secret(String name, String value, EnvironmentVariable old) {
        if (value == null || value.isEmpty()) {
            // Değer gönderilmedi: kayıtlı GİZLİ değer varsa korunur. Düz bir değişken gizliye çevrildiyse
            // düz değer gizli değer olarak sessizce kullanılmaz; yeni değer istenir.
            if (old == null || !old.secret()) {
                throw new BadRequestException("Gizli değişkenin değeri girilmeli: " + name);
            }
            return old;
        }
        checkLength(name, value);
        // Değeri trim'lemiyoruz: şifrenin başındaki/sonundaki boşluk şifrenin parçası olabilir.
        return new EnvironmentVariable(name, true, secretCipher.encrypt(value));
    }

    private static void checkLength(String name, String value) {
        if (value.length() > MAX_VALUE_LENGTH) {
            throw new BadRequestException("Değişken değeri en fazla " + MAX_VALUE_LENGTH + " karakter olabilir: " + name);
        }
    }

    // Denetim kaydı için: "currency, testPassword (gizli)". TreeSet: hep ada göre sıralı.
    private static String labels(List<EnvironmentVariable> variables) {
        TreeSet<String> labels = new TreeSet<>();
        variables.forEach(v -> labels.add(v.secret() ? v.name() + " (gizli)" : v.name()));
        return String.join(", ", labels);
    }
}
