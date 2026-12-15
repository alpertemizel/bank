package com.demir.testhub.environment;

import java.util.Collection;
import java.util.List;

/**
 * API yanıtlarında "hangi proje için hangi ortam" bilgisi (ör. çalıştırma sonucunda, zamanlamada).
 * ProjectEnvironment'ın entity taşımayan, JSON'a çevrilebilen hali.
 */
public record EnvironmentChoice(Long projectId, String projectName, Long environmentId, String environmentName) {

    public static EnvironmentChoice from(ProjectEnvironment e) {
        return new EnvironmentChoice(e.projectId(), e.projectName(), e.environmentId(), e.environmentName());
    }

    public static List<EnvironmentChoice> from(Collection<ProjectEnvironment> environments) {
        return environments.stream().map(EnvironmentChoice::from).toList();
    }
}
