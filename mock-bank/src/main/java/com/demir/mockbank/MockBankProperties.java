package com.demir.mockbank;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * application.yml'daki "mockbank" ayarları.
 *
 * @param clientId        OAuth2 client id'si. TestHub'daki ortamın kimlik bilgisine (OAuth2 client
 *                        credentials) "Client ID" olarak girilir.
 * @param clientSecret    OAuth2 client secret'ı. Sentetik bir değerdir; yalnızca yerel demo içindir.
 * @param tokenLifetime   Verilen access token'ın ömrü (yanıttaki expires_in). Varsayılan 1 saat.
 * @param processingDelay Onaylanan transferin PROCESSING durumunda kalma süresi; sonra SUCCESS olur.
 *                        TestHub'daki "Sorgula (Poll)" adımını göstermek için. Varsayılan 3 sn.
 * @param slowDelay       SLOW modunda transfer oluşturma/onaylama yanıtının geciktirilme süresi.
 *                        TestHub'ın yanıt zaman aşımından (varsayılan 30 sn) uzun olmalı ki istek
 *                        "gitti ama yanıt gelmedi" (BELİRSİZ) olsun. Varsayılan 35 sn.
 */
@ConfigurationProperties("mockbank")
public record MockBankProperties(String clientId,
                                 String clientSecret,
                                 Duration tokenLifetime,
                                 Duration processingDelay,
                                 Duration slowDelay) {

    // Compact constructor: YAML'da olmayan ayarlar null gelir; null yerine varsayılanı tutarız.
    public MockBankProperties {
        clientId = clientId == null ? "testhub" : clientId;
        clientSecret = clientSecret == null ? "testhub-secret" : clientSecret;
        tokenLifetime = tokenLifetime == null ? Duration.ofHours(1) : tokenLifetime;
        processingDelay = processingDelay == null ? Duration.ofSeconds(3) : processingDelay;
        slowDelay = slowDelay == null ? Duration.ofSeconds(35) : slowDelay;
    }
}
