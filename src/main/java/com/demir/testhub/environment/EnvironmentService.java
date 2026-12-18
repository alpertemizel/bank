package com.demir.testhub.environment;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.outbound.UrlGuard;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ortam iş kuralları:
 * - Ortam her zaman var olan bir projeye bağlıdır (proje yoksa 404).
 * - Bir projede aynı isimde iki ortam olamaz (409). İsimler büyük harfe çevrilir: "dev" ve "DEV" aynı ortamdır.
 * - Base URL'nin sonundaki "/" atılır; böylece ileride baseUrl + "/payments" birleştirmesi "//" üretmez.
 * - Base URL, SSRF allowlist'inden geçmeli (UrlGuard); izin verilmeyen adres → 400.
 */
@Service
@Transactional
public class EnvironmentService {

    private final EnvironmentRepository environmentRepository;
    private final ProjectRepository projectRepository;
    private final UrlGuard urlGuard;
    private final AuditService auditService;

    public EnvironmentService(EnvironmentRepository environmentRepository, ProjectRepository projectRepository,
                              UrlGuard urlGuard, AuditService auditService) {
        this.environmentRepository = environmentRepository;
        this.projectRepository = projectRepository;
        this.urlGuard = urlGuard;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<EnvironmentResponse> findAll(Long projectId) {
        // Proje yoksa boş liste değil 404 dönelim; istemci yanlış projeye baktığını anlasın.
        ensureProjectExists(projectId);
        return environmentRepository.findAllByProjectIdOrderByName(projectId).stream()
                .map(EnvironmentResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public EnvironmentResponse findById(Long projectId, Long id) {
        return EnvironmentResponse.from(getEnvironment(projectId, id));
    }

    public EnvironmentResponse create(Long projectId, EnvironmentRequest request) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new NotFoundException("API bulunamadı: " + projectId));
        String name = normalizeName(request.name());
        if (environmentRepository.existsByProjectIdAndName(projectId, name)) {
            throw new ConflictException("Bu API'de bu isimde bir ortam zaten var: " + name);
        }
        Environment saved = environmentRepository.save(
                new Environment(project, name, normalizeBaseUrl(request.baseUrl())));
        auditService.record(projectId, AuditAction.CREATE, AuditTargetType.ENVIRONMENT, saved.getId(), name,
                "Adres: " + saved.getBaseUrl());
        return EnvironmentResponse.from(saved);
    }

    public EnvironmentResponse update(Long projectId, Long id, EnvironmentRequest request) {
        Environment environment = getEnvironment(projectId, id);
        String name = normalizeName(request.name());
        if (environmentRepository.existsByProjectIdAndNameAndIdNot(projectId, name, id)) {
            throw new ConflictException("Bu API'de bu isimde bir ortam zaten var: " + name);
        }
        String baseUrl = normalizeBaseUrl(request.baseUrl());
        // Adres değişikliği güvenlik açısından önemli (istekler artık başka yere gidiyor); eski ve yeni değer kayda geçer.
        String changes = new Changes()
                .add("Ad", environment.getName(), name)
                .add("Adres", environment.getBaseUrl(), baseUrl)
                .summary();
        environment.setName(name);
        environment.setBaseUrl(baseUrl);
        auditService.record(projectId, AuditAction.UPDATE, AuditTargetType.ENVIRONMENT, id, name, changes);
        return EnvironmentResponse.from(environmentRepository.saveAndFlush(environment));
    }

    public void delete(Long projectId, Long id) {
        Environment environment = getEnvironment(projectId, id);
        if (environmentRepository.isUsedInSchedule(id)) {
            throw new ConflictException("Bu ortam bir zamanlamada kullanılıyor. Önce zamanlamayı silin.");
        }
        environmentRepository.delete(environment);
        auditService.record(projectId, AuditAction.DELETE, AuditTargetType.ENVIRONMENT, id, environment.getName(), null);
    }

    private void ensureProjectExists(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new NotFoundException("API bulunamadı: " + projectId);
        }
    }

    /**
     * Ortam bu projeye ait değilse de "bulunamadı" sayılır.
     * public: aynı paketteki EnvironmentCredentialService de kullanıyor. Entity döndüğü için
     * controller'lar çağırmaz; yalnızca servisler arasında kullanılır.
     */
    /**
     * Çok projeli çalıştırma için seçilen ortamları doğrular ve getirir.
     *
     * @param projectIds çalıştırılacak testlerin projeleri, ilk geçtikleri sırayla
     * @param selection  proje → ortam seçimi (istekten ya da zamanlamadan)
     * @return projectIds sırasıyla, her proje için seçilen ortam
     * @throws BadRequestException bir proje için ortam seçilmemişse
     * @throws NotFoundException   proje yoksa ya da seçilen ortam o projenin değilse
     */
    @Transactional(readOnly = true)
    public Map<Long, ProjectEnvironment> resolveSelection(Collection<Long> projectIds, Map<Long, Long> selection) {
        Map<Long, ProjectEnvironment> result = new LinkedHashMap<>();
        for (Long projectId : projectIds) {
            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new NotFoundException("API bulunamadı: " + projectId));
            Long environmentId = selection.get(projectId);
            if (environmentId == null) {
                throw new BadRequestException("'" + project.getName() + "' API'si için ortam seçilmeli");
            }
            Environment environment = environmentRepository.findByIdAndProjectId(environmentId, projectId)
                    .orElseThrow(() -> new NotFoundException("'" + project.getName()
                            + "' API'sinde ortam bulunamadı: " + environmentId));
            result.put(projectId, new ProjectEnvironment(projectId, project.getName(), environment));
        }
        return result;
    }

    /**
     * Kayıtlı bir "proje → ortam" seçimini ekranda gösterilecek hale getirir (adlarıyla). Doğrulama yapmaz;
     * silinmiş bir proje ya da ortam listede yer almaz.
     */
    @Transactional(readOnly = true)
    public List<EnvironmentChoice> describe(Map<Long, Long> selection) {
        Map<Long, Environment> environments = new LinkedHashMap<>();
        environmentRepository.findAllById(selection.values()).forEach(e -> environments.put(e.getId(), e));
        return selection.entrySet().stream()
                .filter(entry -> environments.containsKey(entry.getValue()))
                .map(entry -> {
                    Environment environment = environments.get(entry.getValue());
                    return new EnvironmentChoice(entry.getKey(), environment.getProject().getName(),
                            environment.getId(), environment.getName());
                })
                .sorted(Comparator.comparing(EnvironmentChoice::projectName))
                .toList();
    }

    public Environment getEnvironment(Long projectId, Long id) {
        ensureProjectExists(projectId);
        return environmentRepository.findByIdAndProjectId(id, projectId)
                .orElseThrow(() -> new NotFoundException("Ortam bulunamadı: " + id));
    }

    /**
     * getEnvironment gibi (aynı 404'ler), ama projenin adıyla birlikte. Tek test çalıştırmasının anlık görüntüsü
     * ortamı senaryodaki gibi "PayHub: DEV" diye gösterir. Proje adı LAZY ilişkiden okunduğu için transaction
     * içinde okunmalı; döndükten sonra okunsa hata verirdi.
     */
    @Transactional(readOnly = true)
    public ProjectEnvironment getProjectEnvironment(Long projectId, Long id) {
        Environment environment = getEnvironment(projectId, id);
        return new ProjectEnvironment(projectId, environment.getProject().getName(), environment);
    }

    // Locale.ROOT: dilden bağımsız büyük harf. Türkçe ayarlı bir makinede "uat".toUpperCase()
    // "UAT" yerine noktalı "İ" içeren sonuçlar üretebilir (ör. "test-i" → "TEST-İ"); ROOT bunu önler.
    private static String normalizeName(String name) {
        return name.trim().toUpperCase(Locale.ROOT);
    }

    // static değil: urlGuard alanını kullanıyor.
    private String normalizeBaseUrl(String baseUrl) {
        // DNS'e sormadan kontrol: ortamı VPN dışındayken de tanımlayabilmek için.
        // İstek anında ayrıca urlGuard.resolve() ile IP kontrolü yapılacak (API Explorer).
        urlGuard.validate(baseUrl);
        String url = baseUrl.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }
}
