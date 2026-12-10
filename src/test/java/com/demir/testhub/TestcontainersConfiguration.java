package com.demir.testhub;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Testlerin ortak PostgreSQL'i. Bir test sınıfına @Import(TestcontainersConfiguration.class)
 * eklemek yeterli: Testcontainers Docker'da geçici bir PostgreSQL başlatır,
 * @ServiceConnection da Spring'in datasource ayarlarını bu container'a yönlendirir.
 * Aynı yapılandırmayı kullanan test sınıfları Spring context'ini (ve container'ı) paylaşır.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:17-alpine");
    }
}
