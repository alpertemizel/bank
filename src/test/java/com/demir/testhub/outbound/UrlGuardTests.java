package com.demir.testhub.outbound;

import com.demir.testhub.common.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * UrlGuard'ın birim testi. Spring ve veritabanı yok: UrlGuard'ı "new" ile kendimiz oluşturuyoruz,
 * bu yüzden testler milisaniyeler içinde biter.
 *
 * @ParameterizedTest + @ValueSource: aynı testi listedeki her değerle ayrı ayrı çalıştırır.
 */
class UrlGuardTests {

    private final UrlGuard guard = new UrlGuard(new OutboundProperties(
            List.of("*.demir.local", "payhub-uat.internal", "10.20.30.40", "169.254.169.254", "localhost"),
            false));

    @ParameterizedTest
    @ValueSource(strings = {
            "https://payhub-dev.demir.local",
            "http://a.b.demir.local:8443/api",
            "https://PAYHUB-DEV.Demir.Local/",       // büyük/küçük harf fark etmez
            "https://payhub-dev.demir.local./",      // sondaki nokta DNS'te aynı host
            "https://payhub-uat.internal",
            "http://10.20.30.40:9000"                // özel ağ IP'si, allowlist'te
    })
    void allowsHostsInAllowlist(String url) {
        assertThatCode(() -> guard.validate(url)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://payhub.demirbank.com.tr",       // allowlist dışında (ör. production)
            "https://demir.local",                   // "*.demir.local" alan adının kendisini kapsamaz
            "https://evildemir.local",               // sonek ".demir.local" değil "demir.local"
            "https://demir.local.evil.com",          // izinli adla başlıyor ama başka alan adı
            "http://10.20.30.41",                    // listedeki IP'ye yakın ama aynı değil
            "http://2130706433",                     // 127.0.0.1'in sayı hali
            "http://0177.0.0.1",                     // sekizlik (octal) yazım hilesi
            "http://010.20.30.40"                    // baştaki sıfır: belirsiz, reddedilir
    })
    void rejectsHostsOutsideAllowlistOrMalformedIps(String url) {
        assertThatThrownBy(() -> guard.validate(url)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsNonHttpSchemes() {
        assertThatThrownBy(() -> guard.validate("ftp://payhub-dev.demir.local"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("http");
        assertThatThrownBy(() -> guard.validate("file:///etc/passwd"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsUserInfoInUrl() {
        // Tarayıcı bunu "evil.com"a gider; "@" öncesi yalnızca kullanıcı adıdır.
        assertThatThrownBy(() -> guard.validate("https://payhub-dev.demir.local@evil.com"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> guard.validate("https://user:secret@payhub-dev.demir.local"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("kullanıcı adı");
    }

    @Test
    void rejectsLinkLocalEvenIfAllowlisted() {
        // Biri yanlışlıkla metadata adresini allowlist'e eklese bile engellenir.
        assertThatThrownBy(() -> guard.validate("http://169.254.169.254/latest/meta-data"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("link-local");
    }

    @Test
    void rejectsLoopbackWhenResolvingByDefault() {
        // validate DNS'e sormaz: "localhost" allowlist'te olduğu için geçer...
        assertThatCode(() -> guard.validate("http://localhost:8080")).doesNotThrowAnyException();
        // ...ama resolve onu 127.0.0.1'e çevirir ve loopback olduğu için reddeder.
        assertThatThrownBy(() -> guard.resolve("http://localhost:8080"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("loopback");
    }

    @Test
    void allowsLoopbackWhenEnabled() {
        UrlGuard local = new UrlGuard(new OutboundProperties(List.of("localhost"), true));

        assertThat(local.resolve("http://localhost:8080")).isNotEmpty()
                .allMatch(address -> address.isLoopbackAddress());
    }

    @Test
    void rejectsIpv6LoopbackAndMappedIpv4() {
        UrlGuard v6 = new UrlGuard(new OutboundProperties(List.of("[::1]", "[::ffff:127.0.0.1]"), false));

        assertThatThrownBy(() -> v6.validate("http://[::1]:8080")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> v6.validate("http://[::ffff:127.0.0.1]")).isInstanceOf(BadRequestException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "*.", " "})
    void rejectsAllowAllPatternsAtStartup(String pattern) {
        assertThatThrownBy(() -> new UrlGuard(new OutboundProperties(List.of(pattern), false)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
