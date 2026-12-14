package com.demir.testhub.environment;

/**
 * Test edilen API'ye kimliğimizi nasıl göstereceğimiz.
 *
 * enum: sabit, sınırlı sayıda değer. Veritabanında adıyla ("BEARER") saklanır (@Enumerated(STRING)).
 * Sıra numarasıyla (0, 1, 2) saklasaydık araya yeni bir değer eklemek eski kayıtları bozardı.
 */
public enum AuthType {
    /** Authorization: Bearer &lt;token&gt; */
    BEARER,
    /** Authorization: Basic base64(kullanıcı:şifre) */
    BASIC,
    /** &lt;başlık adı&gt;: &lt;anahtar&gt;, ör. X-API-Key: abc123 */
    API_KEY,
    /**
     * OAuth2 client credentials: client id + client secret ile token adresinden access token alınır,
     * istek "Authorization: Bearer &lt;access token&gt;" ile gider. Bkz. OAuth2TokenService.
     */
    OAUTH2_CLIENT_CREDENTIALS
}
