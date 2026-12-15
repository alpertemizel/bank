package com.demir.testhub.environment;

import java.util.Collection;
import java.util.stream.Collectors;

/**
 * Çok projeli bir çalıştırmada bir proje için seçilen ortam (ör. PayHub → TEST).
 * Proje adı da taşınır: ekranda ve geçmişte "PayHub: TEST" diye gösterilir.
 */
public record ProjectEnvironment(Long projectId, String projectName, Environment environment) {

    private static final int MAX_SUMMARY_LENGTH = 500;

    public Long environmentId() {
        return environment.getId();
    }

    public String environmentName() {
        return environment.getName();
    }

    /**
     * Geçmişe ve loglara yazılan kısa özet. Tek proje: "TEST". Birden çok proje: "Auth: DEV, PayHub: TEST".
     */
    public static String summary(Collection<ProjectEnvironment> environments) {
        String text = environments.size() == 1
                ? environments.iterator().next().environmentName()
                : environments.stream()
                        .map(e -> e.projectName() + ": " + e.environmentName())
                        .collect(Collectors.joining(", "));
        return text.length() <= MAX_SUMMARY_LENGTH ? text : text.substring(0, MAX_SUMMARY_LENGTH - 1) + "…";
    }
}
