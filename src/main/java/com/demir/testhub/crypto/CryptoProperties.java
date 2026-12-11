package com.demir.testhub.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * application.yml'daki "testhub.crypto" ayarları.
 *
 * @param key Base64 ile yazılmış 32 baytlık (256 bit) AES anahtarı. Sunucularda
 *            TESTHUB_CRYPTO_KEY ortam değişkeninden gelmeli; koda ve git'e asla yazılmaz.
 */
@ConfigurationProperties("testhub.crypto")
public record CryptoProperties(String key) {
}
