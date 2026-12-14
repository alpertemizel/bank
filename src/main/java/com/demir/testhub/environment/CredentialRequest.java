package com.demir.testhub.environment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Ortam kimlik bilgisini kaydetme isteği: PUT /api/projects/{p}/environments/{id}/credential
 *
 * Hangi alanın gerektiği tipe bağlı; bu kontroller EnvironmentCredentialService'te:
 * - BEARER:  secret (token)
 * - BASIC:   username + secret (şifre)
 * - API_KEY: headerName + secret (anahtar)
 * - OAUTH2_CLIENT_CREDENTIALS: tokenUrl + username (client id) + secret (client secret); scope isteğe bağlı
 *
 * secret boş bırakılırsa ve tip değişmiyorsa kayıtlı sır korunur. Böylece ekran, sırrı geri
 * okuyamasa da (API onu hiç döndürmez) kullanıcı adını değiştirip kaydedebilir.
 */
public record CredentialRequest(

        @NotNull(message = "Kimlik doğrulama tipi zorunlu")
        AuthType authType,

        @Size(max = 200, message = "Kullanıcı adı en fazla 200 karakter olabilir")
        String username,

        @Size(max = 100, message = "Başlık adı en fazla 100 karakter olabilir")
        String headerName,

        @Size(max = 4000, message = "Secret en fazla 4000 karakter olabilir")
        String secret,

        @Size(max = 500, message = "Token adresi en fazla 500 karakter olabilir")
        String tokenUrl,

        @Size(max = 500, message = "Scope en fazla 500 karakter olabilir")
        String scope
) {

    /**
     * Record'lar toString()'i otomatik üretir ve TÜM alanları yazar. Bu nesne bir gün loglanırsa
     * (ör. log.debug("istek: {}", request)) sır düz metin olarak log'a düşerdi. Bu yüzden eziyoruz.
     */
    @Override
    public String toString() {
        return "CredentialRequest[authType=" + authType + ", username=" + username
                + ", headerName=" + headerName + ", tokenUrl=" + tokenUrl + ", scope=" + scope + ", secret=" + (secret == null ? "null" : "****") + "]";
    }
}
