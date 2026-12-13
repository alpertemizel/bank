package com.demir.testhub.suite;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Takım oluşturma ve güncelleme isteği.
 *
 * {"name": "Hesap uç noktaları", "description": "...", "testCaseIds": [4, 7, 9]}
 *
 * @param testCaseIds takımdaki testler, çalışma sırasıyla. Aynı test bir kez geçebilir (değilse 400).
 */
public record TestSuiteRequest(

        @NotBlank(message = "Takım adı boş olamaz")
        @Size(max = 200, message = "Takım adı en fazla 200 karakter olabilir")
        String name,

        @Size(max = 2000, message = "Açıklama en fazla 2000 karakter olabilir")
        String description,

        @NotEmpty(message = "Takımda en az bir test olmalı")
        @Size(max = TestSuiteRequest.MAX_TESTS, message = "Bir takımda en fazla " + TestSuiteRequest.MAX_TESTS + " test olabilir")
        List<@NotNull(message = "Test seçilmeli") Long> testCaseIds
) {

    // Testler şimdilik sırayla çalışıyor; çok uzun bir takım isteği dakikalarca bekletmesin.
    public static final int MAX_TESTS = 200;
}
