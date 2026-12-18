package com.demir.testhub.project;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.ProjectScope;
import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.audit.Changes;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Proje iş kuralları. Controller yalnızca HTTP ile ilgilenir; "isim benzersiz olmalı",
 * "olmayan proje silinemez" gibi kurallar burada.
 *
 * @Transactional: metodun içindeki tüm veritabanı işlemleri tek bir transaction'da çalışır;
 * hata olursa hepsi geri alınır (rollback). Sınıfa koyunca tüm public metotlara uygulanır.
 * readOnly = true: sadece okuyan metotlar için; Hibernate değişiklik takibi yapmaz, daha hafif çalışır.
 */
@Service
@Transactional
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final AuditService auditService;
    private final AccessService accessService;

    // Constructor injection: Spring, ProjectRepository nesnesini buraya kendisi verir.
    public ProjectService(ProjectRepository projectRepository, AuditService auditService, AccessService accessService) {
        this.projectRepository = projectRepository;
        this.auditService = auditService;
        this.accessService = accessService;
    }

    /** Yalnızca kullanıcının rolü olan API'ler. */
    @Transactional(readOnly = true)
    public List<ProjectResponse> findAll() {
        ProjectScope visible = accessService.visibleProjects();
        return projectRepository.findAll(Sort.by("name")).stream()
                .filter(p -> visible.covers(List.of(p.getId())))
                .map(ProjectResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProjectResponse findById(Long id) {
        return ProjectResponse.from(getProject(id));
    }

    public ProjectResponse create(ProjectRequest request) {
        String name = request.name().trim();
        if (projectRepository.existsByName(name)) {
            throw new ConflictException("Bu isimde bir API zaten var: " + name);
        }
        Project saved = projectRepository.save(new Project(name, request.description()));
        auditService.record(saved.getId(), AuditAction.CREATE, AuditTargetType.PROJECT, saved.getId(), name, null);
        return ProjectResponse.from(saved);
    }

    public ProjectResponse update(Long id, ProjectRequest request) {
        Project project = getProject(id);
        String name = request.name().trim();
        if (projectRepository.existsByNameAndIdNot(name, id)) {
            throw new ConflictException("Bu isimde bir API zaten var: " + name);
        }
        // Değişiklik özeti, alanlar değişmeden ÖNCE hazırlanır (eski değerler lazım).
        String changes = new Changes()
                .add("Ad", project.getName(), name)
                .add("Açıklama", project.getDescription(), request.description())
                .summary();
        project.setName(name);
        project.setDescription(request.description());
        auditService.record(id, AuditAction.UPDATE, AuditTargetType.PROJECT, id, name, changes);
        // saveAndFlush: UPDATE'i hemen veritabanına gönderir; böylece @UpdateTimestamp
        // yeni updatedAt değerini yanıt oluşturulmadan önce doldurmuş olur.
        return ProjectResponse.from(projectRepository.saveAndFlush(project));
    }

    public void delete(Long id) {
        Project project = getProject(id);
        // Senaryo, takım ve zamanlamalar projelerden bağımsız (V14) ve başka projelerin testlerini de içerebilir.
        // Proje silinseydi veritabanı bu projenin testlerini adımlardan sessizce çıkarırdı (CASCADE);
        // senaryo kullanıcı fark etmeden bozulurdu. Bu yüzden önce kullanıcıdan ayırmasını istiyoruz.
        if (projectRepository.hasTestsInScenarioOrSuite(id)) {
            throw new ConflictException("Bu API'nin testleri bir senaryoda ya da test setinde kullanılıyor. "
                    + "Önce onlardan çıkarın.");
        }
        if (projectRepository.hasEnvironmentsInSchedule(id)) {
            throw new ConflictException("Bu API'nin bir ortamı bir zamanlamada kullanılıyor. Önce zamanlamayı silin.");
        }
        // V1__init.sql'deki ON DELETE CASCADE sayesinde projenin ortamları da silinir.
        projectRepository.delete(project);
        // Kayıt projeyle birlikte silinmez (audit_event'te yabancı anahtar yok).
        auditService.record(id, AuditAction.DELETE, AuditTargetType.PROJECT, id, project.getName(), null);
    }

    /** Ortak yardımcı: projeyi bul, yoksa 404'e dönüşecek exception fırlat. */
    private Project getProject(Long id) {
        return projectRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("API bulunamadı: " + id));
    }
}
