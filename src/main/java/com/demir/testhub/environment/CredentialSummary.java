package com.demir.testhub.environment;

/**
 * Kimlik bilgisinin API'den dışarı verilen hali. Sırrın kendisi YOK; yalnızca maskeli hali var.
 *
 * @param maskedSecret "****" ya da uzun token'larda son 4 karakteriyle "****abcd"
 *                     (hangi token'ın kayıtlı olduğunu tanımak için).
 */
public record CredentialSummary(
        AuthType authType,
        String username,
        String headerName,
        String maskedSecret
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
                environment.getAuthSecretMasked()
        );
    }
}
