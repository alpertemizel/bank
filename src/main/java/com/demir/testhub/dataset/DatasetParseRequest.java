package com.demir.testhub.dataset;

import jakarta.validation.constraints.NotNull;

/**
 * İçe aktarma önizlemesi isteği: dosyanın metni ve biçimi. Ekran dosyayı okuyup metnini gönderir.
 * Kaydetmez; yanıttaki tabloyu kullanıcı görür, düzeltir ve normal kaydetme ile kaydeder.
 *
 * Boyut sınırı TestHub'a gelen her istekte olduğu gibi testhub.limits.max-request-size (RequestSizeFilter).
 */
public record DatasetParseRequest(

        @NotNull(message = "Dosya biçimi seçilmeli (CSV ya da JSON)")
        DatasetFormat format,

        @NotNull(message = "Dosya içeriği boş olamaz")
        String content
) {

    // İçerik loglara yazılmasın: test verisi de olsa yüzlerce satır log'u doldurur.
    @Override
    public String toString() {
        return "DatasetParseRequest[format=" + format + ", content=" + (content == null ? 0 : content.length())
                + " karakter]";
    }
}
