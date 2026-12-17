package com.demir.testhub.outbound;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.util.List;

/**
 * TestHub'ın dışarıya (test edilen API'lere) atacağı isteklerin ayarları.
 * application.yml'daki "testhub.outbound" bölümünü okur.
 *
 * @ConfigurationProperties: YAML'daki ayarları bir Java nesnesine bağlar. "allowed-hosts" gibi
 * tireli adlar otomatik olarak "allowedHosts" alanına eşlenir (Spring buna "relaxed binding" der).
 * Record kullandığımız için ayarlar uygulama açıldıktan sonra değiştirilemez.
 *
 * @param allowedHosts    İstek atılmasına izin verilen host'lar. İki biçim desteklenir:
 *                        tam ad ("payhub-uat.internal", "10.20.30.40") veya
 *                        joker ("*.demir.local" → "payhub-dev.demir.local", "a.b.demir.local";
 *                        ama "demir.local"un kendisi değil).
 * @param allowLoopback   true ise 127.0.0.1 / localhost gibi makinenin kendisini gösteren adreslere izin verilir.
 *                        Yalnızca yerelde sahte (mock) bir API'ye karşı denemek için; varsayılan false.
 * @param connectTimeout  Hedef sunucuyla bağlantı kurmak için en fazla bekleme süresi. Varsayılan 5 sn.
 * @param responseTimeout Bir isteğin (bağlantı + yanıtın tamamı) en fazla süresi. Varsayılan 30 sn.
 * @param maxResponseSize Yanıt gövdesinin en fazla bu kadarı okunur, fazlası kesilir. Varsayılan 1MB.
 * @param retryBaseDelay  Tekrar denemeler arasındaki ilk bekleme; sonrakiler ikiye katlanır (1 sn, 2 sn, 4 sn).
 *                        Varsayılan 1 sn. Bkz. RetryPolicy.
 * @param maxRetryAfter   Sunucu Retry-After ile bundan uzun beklemeyi isterse tekrar denenmez. Varsayılan 30 sn.
 *                        Duration ve DataSize: Spring YAML'daki "5s", "30s", "1MB" gibi yazımları bu tiplere çevirir.
 */
@ConfigurationProperties("testhub.outbound")
public record OutboundProperties(List<String> allowedHosts,
                                 boolean allowLoopback,
                                 Duration connectTimeout,
                                 Duration responseTimeout,
                                 DataSize maxResponseSize,
                                 Duration retryBaseDelay,
                                 Duration maxRetryAfter) {

    // Record'un "compact constructor"ı: alanlar atanmadan önce çalışır.
    // YAML'da bir ayar hiç yoksa null gelir; null yerine varsayılan değer tutarak her yerde null kontrolünden kurtuluyoruz.
    // @ConstructorBinding: aşağıda ikinci bir constructor olduğu için Spring'e "ayarları BU constructor ile doldur" diyoruz.
    @ConstructorBinding
    public OutboundProperties {
        allowedHosts = allowedHosts == null ? List.of() : List.copyOf(allowedHosts);
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(5) : connectTimeout;
        responseTimeout = responseTimeout == null ? Duration.ofSeconds(30) : responseTimeout;
        maxResponseSize = maxResponseSize == null ? DataSize.ofMegabytes(1) : maxResponseSize;
        retryBaseDelay = retryBaseDelay == null ? Duration.ofSeconds(1) : retryBaseDelay;
        maxRetryAfter = maxRetryAfter == null ? Duration.ofSeconds(30) : maxRetryAfter;
    }

    /** Testlerde kısa yazım için: süre ve boyut ayarları varsayılan kalır. */
    public OutboundProperties(List<String> allowedHosts, boolean allowLoopback) {
        this(allowedHosts, allowLoopback, null, null, null, null, null);
    }
}
