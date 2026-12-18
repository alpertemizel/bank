package com.demir.testhub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

// exclude: Spring Boot, kullanıcı sistemi tanımlanmamışsa rastgele şifreli bir "user" hesabı açıp şifresini loga yazar.
// Kendi kullanıcılarımız var (user paketi); o otomatik ayarı kapatıyoruz.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
// @ConfigurationPropertiesScan: @ConfigurationProperties ile işaretli sınıfları (ör. OutboundProperties)
// bulur ve application.yml'daki ayarlarla doldurur.
@ConfigurationPropertiesScan
// @EnableScheduling: @Scheduled ile işaretli metotları (ör. RunHistoryCleanup) zamanı gelince çalıştırır.
@EnableScheduling
public class TestHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(TestHubApplication.class, args);
    }

}
