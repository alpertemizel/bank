package com.demir.testhub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
// @ConfigurationPropertiesScan: @ConfigurationProperties ile işaretli sınıfları (ör. OutboundProperties)
// bulur ve application.yml'daki ayarlarla doldurur.
@ConfigurationPropertiesScan
public class TestHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(TestHubApplication.class, args);
    }

}
