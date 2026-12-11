package com.demir.testhub.environment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Ortam oluşturma ve güncelleme isteğinin gövdesi.
 * projectId gövdede yok: URL'den (/api/projects/{projectId}/environments) gelir.
 *
 * @Pattern: değerin bir düzenli ifadeye (regex) uymasını şart koşar.
 * Buradaki regex: "http:// veya https:// ile başlasın, sonrasında boşluksuz en az bir karakter olsun".
 * Hangi adreslere gerçekten istek atılabileceğini (SSRF allowlist) ayrıca servis UrlGuard ile kontrol eder.
 */
public record EnvironmentRequest(

        @NotBlank(message = "Ortam adı boş olamaz")
        @Size(max = 50, message = "Ortam adı en fazla 50 karakter olabilir")
        String name,

        @NotBlank(message = "Base URL boş olamaz")
        @Size(max = 500, message = "Base URL en fazla 500 karakter olabilir")
        @Pattern(regexp = "^\\s*https?://\\S+\\s*$", message = "Base URL http:// veya https:// ile başlamalı")
        String baseUrl
) {
}
