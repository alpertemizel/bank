package com.demir.testhub.apispec;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.project.Project;
import com.demir.testhub.project.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * OpenAPI import iş kuralları:
 * - Spec her zaman var olan bir projeye yüklenir (proje yoksa 404).
 * - Dosya geçerli bir OpenAPI/Swagger tanımı olmalı ve en az bir endpoint içermeli (değilse 400).
 * - Bir projede aynı başlıkta (info.title) iki spec olamaz (409).
 */
@Service
@Transactional
public class ApiSpecService {

    private final ApiSpecRepository apiSpecRepository;
    private final ApiEndpointRepository apiEndpointRepository;
    private final ProjectRepository projectRepository;
    private final OpenApiSpecParser parser;
    private final AuditService auditService;

    public ApiSpecService(ApiSpecRepository apiSpecRepository, ApiEndpointRepository apiEndpointRepository,
                          ProjectRepository projectRepository, OpenApiSpecParser parser, AuditService auditService) {
        this.apiSpecRepository = apiSpecRepository;
        this.apiEndpointRepository = apiEndpointRepository;
        this.projectRepository = projectRepository;
        this.parser = parser;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<ApiSpecResponse> findAll(Long projectId) {
        ensureProjectExists(projectId);
        return apiSpecRepository.findSummariesByProjectId(projectId);
    }

    @Transactional(readOnly = true)
    public ApiSpecResponse findById(Long projectId, Long id) {
        ApiSpec spec = getSpec(projectId, id);
        return ApiSpecResponse.from(spec, apiEndpointRepository.countByApiSpecId(id));
    }

    @Transactional(readOnly = true)
    public List<ApiEndpointResponse> findEndpoints(Long projectId, Long specId) {
        getSpec(projectId, specId);
        return apiEndpointRepository.findAllByApiSpecIdOrderById(specId).stream()
                .map(ApiEndpointResponse::from)
                .toList();
    }

    /**
     * MultipartFile: tarayıcıdan "dosya yükle" formuyla gelen dosya. İçeriğini, adını, boyutunu verir.
     *
     * @Transactional sayesinde spec ve endpoint'ler ya hep birlikte kaydedilir ya hiç:
     * ortada bir hata olursa yarım kalmış bir spec veritabanında kalmaz.
     */
    public ApiSpecResponse importSpec(Long projectId, MultipartFile file) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new NotFoundException("Proje bulunamadı: " + projectId));

        String content = readContent(file);
        OpenApiSpecParser.ParsedSpec parsed = parser.parse(content);

        if (apiSpecRepository.existsByProjectIdAndTitle(projectId, parsed.title())) {
            throw new ConflictException("Bu projede bu başlıkta bir API tanımı zaten var: " + parsed.title());
        }

        ApiSpec spec = apiSpecRepository.save(
                new ApiSpec(project, parsed.title(), parsed.version(), file.getOriginalFilename(), content));

        List<ApiEndpoint> endpoints = parsed.endpoints().stream()
                .map(e -> new ApiEndpoint(spec, e.httpMethod(), e.path(), e.operationId(),
                        e.summary(), e.tag(), e.deprecated()))
                .toList();
        apiEndpointRepository.saveAll(endpoints);

        // flush: INSERT'leri şimdi veritabanına gönder ki createdAt dolu dönsün
        // ve olası bir kısıt hatası bu metot içinde ortaya çıksın.
        apiSpecRepository.flush();
        auditService.record(projectId, AuditAction.IMPORT, AuditTargetType.API_SPEC, spec.getId(), parsed.title(),
                "Sürüm: " + parsed.version() + "; " + endpoints.size() + " endpoint; dosya: " + file.getOriginalFilename());
        return ApiSpecResponse.from(spec, endpoints.size());
    }

    /** Spec silinince endpoint'leri de veritabanındaki ON DELETE CASCADE ile silinir. */
    public void delete(Long projectId, Long id) {
        ApiSpec spec = getSpec(projectId, id);
        apiSpecRepository.delete(spec);
        auditService.record(projectId, AuditAction.DELETE, AuditTargetType.API_SPEC, id, spec.getTitle(), null);
    }

    private static String readContent(MultipartFile file) {
        if (file.isEmpty()) {
            throw new BadRequestException("Dosya boş");
        }
        try {
            String content = new String(file.getBytes(), StandardCharsets.UTF_8);
            // Bazı Windows editörleri UTF-8 dosyanın başına görünmez bir "BOM" karakteri (﻿) ekler;
            // JSON/YAML okuyucuyu şaşırtmasın diye atıyoruz.
            return content.startsWith("﻿") ? content.substring(1) : content;
        } catch (IOException e) {
            throw new UncheckedIOException("Yüklenen dosya okunamadı", e);
        }
    }

    private void ensureProjectExists(Long projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new NotFoundException("Proje bulunamadı: " + projectId);
        }
    }

    private ApiSpec getSpec(Long projectId, Long id) {
        ensureProjectExists(projectId);
        return apiSpecRepository.findByIdAndProjectId(id, projectId)
                .orElseThrow(() -> new NotFoundException("API tanımı bulunamadı: " + id));
    }
}
