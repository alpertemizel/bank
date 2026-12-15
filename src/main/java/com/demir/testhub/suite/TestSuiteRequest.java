package com.demir.testhub.suite;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Takım oluşturma ve güncelleme isteği.
 *
 * {"name": "Hesap uç noktaları", "description": "...", "testCaseIds": [4, 7, 9], "defaultVariables": {"petId": "1"}}
 *
 * @param testCaseIds      takımdaki testler, çalışma sırasıyla. Aynı test bir kez geçebilir (değilse 400).
 * @param defaultVariables varsayılan başlangıç değişkenleri; çalıştırırken/zamanlamada girilen değer bunun üzerine
 *                         yazar. Düz metin saklanır: adı token/şifre gibi olan kabul edilmez. Gönderilmezse boş.
 */
public record TestSuiteRequest(

        @NotBlank(message = "Test seti adı boş olamaz")
        @Size(max = 200, message = "Test seti adı en fazla 200 karakter olabilir")
        String name,

        @Size(max = 2000, message = "Açıklama en fazla 2000 karakter olabilir")
        String description,

        @NotEmpty(message = "Test setinde en az bir test olmalı")
        @Size(max = TestSuiteRequest.MAX_TESTS, message = "Bir test setinde en fazla " + TestSuiteRequest.MAX_TESTS + " test olabilir")
        List<@NotNull(message = "Test seçilmeli") Long> testCaseIds,

        @Size(max = 100, message = "En fazla 100 varsayılan değişken olabilir")
        Map<String, String> defaultVariables
) {

    // Testler şimdilik sırayla çalışıyor; çok uzun bir takım isteği dakikalarca bekletmesin.
    public static final int MAX_TESTS = 200;

    // Eski istemciler bu alanı göndermese de servis hep boş olmayan bir Map görsün.
    public TestSuiteRequest {
        defaultVariables = defaultVariables == null ? Map.of() : defaultVariables;
    }
}
