package com.demir.testhub.outbound;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * TestHub'ın dışarıya (test edilen API'lere) atacağı isteklerin ayarları.
 * application.yml'daki "testhub.outbound" bölümünü okur.
 *
 * @ConfigurationProperties: YAML'daki ayarları bir Java nesnesine bağlar. "allowed-hosts" gibi
 * tireli adlar otomatik olarak "allowedHosts" alanına eşlenir (Spring buna "relaxed binding" der).
 * Record kullandığımız için ayarlar uygulama açıldıktan sonra değiştirilemez.
 *
 * @param allowedHosts  İstek atılmasına izin verilen host'lar. İki biçim desteklenir:
 *                      tam ad ("payhub-uat.internal", "10.20.30.40") veya
 *                      joker ("*.demir.local" → "payhub-dev.demir.local", "a.b.demir.local";
 *                      ama "demir.local"un kendisi değil).
 * @param allowLoopback true ise 127.0.0.1 / localhost gibi makinenin kendisini gösteren adreslere izin verilir.
 *                      Yalnızca yerelde sahte (mock) bir API'ye karşı denemek için; varsayılan false.
 */
@ConfigurationProperties("testhub.outbound")
public record OutboundProperties(List<String> allowedHosts, boolean allowLoopback) {

    // Record'un "compact constructor"ı: alanlar atanmadan önce çalışır.
    // YAML'da liste hiç yoksa null gelir; null yerine boş liste tutarak her yerde null kontrolünden kurtuluyoruz.
    public OutboundProperties {
        allowedHosts = allowedHosts == null ? List.of() : List.copyOf(allowedHosts);
    }
}
