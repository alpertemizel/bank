package com.demir.testhub.project;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Proje kimliklerinden adlara çeviri. Çok projeli senaryo/takım/zamanlama ekranları her adımın yanında
 * "PayHub" gibi proje adını gösterir; her proje için ayrı sorgu atmamak için hepsini tek sorguda getirir.
 */
@Component
public class ProjectNames {

    private final ProjectRepository projectRepository;

    public ProjectNames(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    /** Bulunamayan (silinmiş) projeler haritada yer almaz. */
    @Transactional(readOnly = true)
    public Map<Long, String> of(Collection<Long> projectIds) {
        return projectRepository.findAllById(projectIds).stream()
                .collect(Collectors.toMap(Project::getId, Project::getName));
    }
}
