package com.demir.testhub.environment;

import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Ortam iş kuralları:
 * - Ortam her zaman var olan bir projeye bağlıdır (proje yoksa 404).
 * - Bir projede aynı isimde iki ortam olamaz (409). İsimler büyük harfe çevrilir: "dev" ve "DEV" aynı ortamdır.
 * - Base URL'nin sonundaki "/" atılır; böylece ileride baseUrl + "/payments" birleştirmesi "//" üretmez.
 */
@Service
@Transactional
public class EnvironmentService {

    private final EnvironmentRepository environmentRepository;
    private final ProjectRepository projectRepository;

    public EnvironmentService(EnvironmentRepository environmentRepository, ProjectRepository projectRepository) {
        this.environmentRepository = environmentRepository;
        this.projectRepository = projectRepository;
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
                .orElseThrow(() -> new NotFoundException("Proje bulunamadı: " + projectId));
        String name = normalizeName(request.name());
        if (environmentRepository.existsByProjectIdAndName(projectId, name)) {
            throw new ConflictException("Bu projede bu isimde bir ortam zaten var: " + name);
        }
        Environment saved = environmentRepository.save(
                new Environment(project, name, normalizeBaseUrl(request.baseUrl())));
        return EnvironmentResponse.from(saved);
    }

    public EnvironmentResponse update(Long projectId, Long id, EnvironmentRequest request) {
        Environment environment = getEnvironment(projectId, id);
        String name = normalizeName(request.name());
        if (environmentRepository.existsByProjectIdAndNameAndIdNot(projectId, name, id)) {
            throw new ConflictException("Bu projede bu isimde bir ortam zaten var: " + name);
        }
        environment.setName(name);
        environment.setBaseUrl(normalizeBaseUrl(request.baseUrl()));
        return EnvironmentResponse.from(environmentRepository.saveAndFlush(environment));
    }

    public void delete(Long projectId, Long id) {
        environmentRepository.delete(getEnvironment(projectId, id));
    }

    private void ensureProjectExists(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new NotFoundException("Proje bulunamadı: " + projectId);
        }
    }

    /** Ortam bu projeye ait değilse de "bulunamadı" sayılır. */
    private Environment getEnvironment(Long projectId, Long id) {
        ensureProjectExists(projectId);
        return environmentRepository.findByIdAndProjectId(id, projectId)
                .orElseThrow(() -> new NotFoundException("Ortam bulunamadı: " + id));
    }

    // Locale.ROOT: dilden bağımsız büyük harf. Türkçe ayarlı bir makinede "uat".toUpperCase()
    // "UAT" yerine noktalı "İ" içeren sonuçlar üretebilir (ör. "test-i" → "TEST-İ"); ROOT bunu önler.
    private static String normalizeName(String name) {
        return name.trim().toUpperCase(Locale.ROOT);
    }

    private static String normalizeBaseUrl(String baseUrl) {
        String url = baseUrl.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }
}
