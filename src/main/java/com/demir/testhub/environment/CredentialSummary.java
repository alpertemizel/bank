package com.demir.testhub.environment;

/**
 * Kimlik bilgisinin API'den dışarı verilen hali. Sırrın kendisi YOK; yalnızca maskeli hali var.
 *
 * @param maskedSecret "****" ya da uzun token'larda son 4 karakteriyle "****abcd"
 *                     (hangi token'ın kayıtlı olduğunu tanımak için).
 * @param tokenUrl     yalnızca OAuth2: token adresi (sır değil, olduğu gibi gösterilir)
 * @param scope        yalnızca OAuth2: istenen yetkiler; yoksa null
 */
public record CredentialSummary(
        AuthType authType,
        String username,
        String headerName,
        String maskedSecret,
        String tokenUrl,
        String scope
) {

    /** Ortamın kimlik bilgisi yoksa null döner; JSON'da "credential": null olarak görünür. */
    static CredentialSummary from(Environment environment) {
        if (environment.getAuthType() == null) {
            return null;
        }
        return new CredentialSummary(
                environment.getAuthType(),
                environment.getAuthUsername(),
                environment.getAuthHeaderName(),
                environment.getAuthSecretMasked(),
                environment.getAuthTokenUrl(),
                environment.getAuthScope()
        );
    }
}
