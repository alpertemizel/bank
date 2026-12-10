package com.demir.testhub.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Proje oluşturma ve güncelleme isteğinin gövdesi (JSON → Java).
 *
 * record: alanları, constructor'ı, getter'ları (name(), description()), equals/hashCode'u
 * Java'nın kendisinin ürettiği, değiştirilemez (immutable) veri sınıfı.
 *
 * Doğrulama kuralları (@NotBlank, @Size) controller'da @Valid ile tetiklenir;
 * kural bozulursa istek service'e hiç ulaşmadan 400 Bad Request döner.
 * Sınırlar V1__init.sql'deki sütun uzunluklarıyla aynıdır.
 */
public record ProjectRequest(

        @NotBlank(message = "Proje adı boş olamaz")
        @Size(max = 100, message = "Proje adı en fazla 100 karakter olabilir")
        String name,

        @Size(max = 1000, message = "Açıklama en fazla 1000 karakter olabilir")
        String description
) {
}
