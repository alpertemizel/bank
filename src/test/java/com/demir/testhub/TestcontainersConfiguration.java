package com.demir.testhub;

import com.demir.testhub.user.AppUserRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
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

    /**
     * Giriş zorunlu (V28): testlerin her isteğine varsayılan olarak bir sistem yöneticisi ve CSRF belirteci ekler.
     * Test, isteğe .with(TestUsers.as(baskaKullanici)) yazarsa o geçerli olur.
     */
    @Bean
    MockMvcBuilderCustomizer requestsAsAdmin(ObjectProvider<AppUserRepository> users) {
        return builder -> builder.defaultRequest(MockMvcRequestBuilders.get("/")
                .with(request -> TestUsers.as(TestUsers.find(users.getObject(), TestUsers.ADMIN, true))
                        .postProcessRequest(request))
                .with(SecurityMockMvcRequestPostProcessors.csrf()));
    }
}
