package com.demir.mockbank;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * Mock Banka uygulaması.
 *
 * TestHub'ın gösterilmesi zor özelliklerini (formüllü doğrulama, Poll, temizlik adımı, tekrar deneme,
 * BELİRSİZ sonuç, regresyon) gerçekçi bir para transferi akışıyla göstermek için yazıldı. httpbin gibi
 * genel servisler durum (bakiye, transfer) tutmadığı için bu akışı çalıştıramaz.
 *
 * Tüm veriler SENTETİKTİR ve bellekte durur; uygulama yeniden başlayınca ya da POST /admin/reset ile
 * başlangıç haline döner.
 */
@SpringBootApplication
// @ConfigurationPropertiesScan: MockBankProperties gibi @ConfigurationProperties sınıflarını bulur ve
// application.yml'daki "mockbank" ayarlarıyla doldurur.
@ConfigurationPropertiesScan
public class MockBankApplication {

    public static void main(String[] args) {
        SpringApplication.run(MockBankApplication.class, args);
    }

    /**
     * Uygulamanın "şu an"ı. Kod Instant.now() yerine bu saati kullanır; testler kendi saatlerini verip
     * zamanı ileri sarabilir (ör. "transfer 3 sn sonra tamamlanır" kuralını beklemeden denemek için).
     */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
