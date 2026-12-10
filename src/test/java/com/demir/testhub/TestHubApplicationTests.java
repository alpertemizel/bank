package com.demir.testhub;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Uygulamanın gerçek bir PostgreSQL ile ayağa kalktığını doğrular.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TestHubApplicationTests {

    @Test
    void contextLoads() {
    }

}
