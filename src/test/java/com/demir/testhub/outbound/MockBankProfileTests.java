package com.demir.testhub.outbound;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "mock-bank" profilinin (application-mock-bank.yml) allowlist'i, ana listenin yerine geçer
 * (Spring listeleri birleştirmez). Ana listeye eklenen bir host profilde unutulursa, profil açıkken o
 * host'a istek atılamaz. Bu test o unutkanlığı yakalar. Spring bağlamı açmaz; yalnızca iki YAML'ı okur.
 */
class MockBankProfileTests {

    private static final String KEY = "testhub.outbound.allowed-hosts";

    @Test
    void profileKeepsEveryMainHostAndAddsOnlyLoopback() throws IOException {
        List<String> main = allowedHosts("application.yml");
        List<String> profile = allowedHosts("application-mock-bank.yml");

        assertThat(main).isNotEmpty().doesNotContain("localhost", "127.0.0.1");
        assertThat(profile).containsAll(main);
        assertThat(profile).containsOnly(concat(main, "localhost", "127.0.0.1"));
    }

    @Test
    void loopbackIsAllowedOnlyInTheProfile() throws IOException {
        assertThat(load("application.yml").getProperty("testhub.outbound.allow-loopback")).hasToString("false");
        assertThat(load("application-mock-bank.yml").getProperty("testhub.outbound.allow-loopback")).hasToString("true");
    }

    // YAML'daki liste "anahtar[0]", "anahtar[1]" ... diye düz özelliklere açılır.
    private static List<String> allowedHosts(String file) throws IOException {
        PropertySource<?> source = load(file);
        List<String> hosts = new ArrayList<>();
        for (int i = 0; source.containsProperty(KEY + "[" + i + "]"); i++) {
            hosts.add(String.valueOf(source.getProperty(KEY + "[" + i + "]")));
        }
        return hosts;
    }

    private static PropertySource<?> load(String file) throws IOException {
        return new YamlPropertySourceLoader().load(file, new ClassPathResource(file)).getFirst();
    }

    private static String[] concat(List<String> list, String... more) {
        List<String> all = new ArrayList<>(list);
        all.addAll(List.of(more));
        return all.toArray(String[]::new);
    }
}
