package com.demir.testhub.project;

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

    // Constructor injection: Spring, ProjectRepository nesnesini buraya kendisi verir.
    public ProjectService(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    @Transactional(readOnly = true)
    public List<ProjectResponse> findAll() {
        return projectRepository.findAll(Sort.by("name")).stream()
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
            throw new ConflictException("Bu isimde bir proje zaten var: " + name);
        }
        Project saved = projectRepository.save(new Project(name, request.description()));
        return ProjectResponse.from(saved);
    }

    public ProjectResponse update(Long id, ProjectRequest request) {
        Project project = getProject(id);
        String name = request.name().trim();
        if (projectRepository.existsByNameAndIdNot(name, id)) {
            throw new ConflictException("Bu isimde bir proje zaten var: " + name);
        }
        project.setName(name);
        project.setDescription(request.description());
        // saveAndFlush: UPDATE'i hemen veritabanına gönderir; böylece @UpdateTimestamp
        // yeni updatedAt değerini yanıt oluşturulmadan önce doldurmuş olur.
        return ProjectResponse.from(projectRepository.saveAndFlush(project));
    }

    public void delete(Long id) {
        Project project = getProject(id);
        // V1__init.sql'deki ON DELETE CASCADE sayesinde projenin ortamları da silinir.
        projectRepository.delete(project);
    }

    /** Ortak yardımcı: projeyi bul, yoksa 404'e dönüşecek exception fırlat. */
    private Project getProject(Long id) {
        return projectRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Proje bulunamadı: " + id));
    }
}
