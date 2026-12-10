package com.demir.testhub;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Uygulamanın gerçek bir PostgreSQL ile ayağa kalktığını doğrular.
 * Testcontainers, test süresince Docker'da geçici bir PostgreSQL başlatır.
 */
@SpringBootTest
@Import(TestHubApplicationTests.PostgresConfig.class)
class TestHubApplicationTests {

    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresConfig {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:17-alpine");
        }
    }

    @Test
    void contextLoads() {
    }

}
