package com.demir.testhub.limits;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * Çalıştırma sınırları: application.yml'daki "testhub.limits" bölümü.
 *
 * Şartname: "Request timeouts, concurrency limits and payload size limits." Tek bir isteğin zaman aşımı ve
 * yanıt boyutu zaten testhub.outbound altında (OutboundProperties); burada platformun bütününü koruyan sınırlar var.
 *
 * @param maxConcurrentRuns           Tüm platformda aynı anda en fazla kaç çalıştırma (test/senaryo/takım/Explorer
 *                                    isteği) olabilir. Varsayılan 8.
 * @param maxConcurrentRunsPerProject Tek bir projede aynı anda en fazla kaç çalıştırma olabilir. Varsayılan 3.
 *                                    Böylece bir ekip tüm kapasiteyi tek başına dolduramaz.
 * @param maxRunDuration              Bir senaryo/takım çalıştırmasının toplam süresi. Aşılınca kalan testler
 *                                    çalıştırılmaz. Varsayılan 10 dk.
 * @param maxRequestSize              TestHub'a gelen bir HTTP isteğinin gövdesi en fazla bu kadar olabilir
 *                                    (JSON ve dosya yükleme). Varsayılan 6MB.
 * @param cleanupGrace                Süre sınırı dolduktan sonra senaryonun temizlik adımlarına verilen ek süre
 *                                    (Faz 4c). Varsayılan 30 sn.
 */
@ConfigurationProperties("testhub.limits")
public record LimitProperties(int maxConcurrentRuns,
                              int maxConcurrentRunsPerProject,
                              Duration maxRunDuration,
                              DataSize maxRequestSize,
                              Duration cleanupGrace) {

    // YAML'da olmayan int ayarlar 0, nesneler null gelir; ikisini de varsayılana çeviriyoruz.
    public LimitProperties {
        maxConcurrentRuns = maxConcurrentRuns <= 0 ? 8 : maxConcurrentRuns;
        maxConcurrentRunsPerProject = maxConcurrentRunsPerProject <= 0 ? 3 : maxConcurrentRunsPerProject;
        maxRunDuration = maxRunDuration == null ? Duration.ofMinutes(10) : maxRunDuration;
        maxRequestSize = maxRequestSize == null ? DataSize.ofMegabytes(6) : maxRequestSize;
        cleanupGrace = cleanupGrace == null || cleanupGrace.isNegative() ? Duration.ofSeconds(30) : cleanupGrace;
    }
}
