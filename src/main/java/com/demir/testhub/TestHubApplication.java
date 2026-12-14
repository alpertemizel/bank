package com.demir.testhub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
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
