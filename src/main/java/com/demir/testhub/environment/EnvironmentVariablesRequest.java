package com.demir.testhub.environment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Bir ortamın değişkenlerinin TAMAMI (liste olduğu gibi kaydedilir; listede olmayan değişken silinir).
 *
 * {"variables": [
 *    {"name": "currency", "value": "KGS", "secret": false},
 *    {"name": "testPassword", "value": "Gizli123!", "secret": true},
 *    {"name": "otpSeed", "value": null, "secret": true}      ← değer yok: kayıtlı gizli değer korunur
 * ]}
 *
 * Gizli değerler API'den hiç geri dönmez (ekran •••• gösterir); bu yüzden ekran, kullanıcı değiştirmediği gizli
 * değişkeni değersiz gönderir: "değiştirmek istemiyorum" demek (kimlik bilgisindeki sır gibi).
 */
public record EnvironmentVariablesRequest(

        @NotNull(message = "Değişken listesi gönderilmeli (boş liste: hepsini sil)")
        @Size(max = EnvironmentVariablesRequest.MAX_VARIABLES,
                message = "Bir ortamda en fazla " + EnvironmentVariablesRequest.MAX_VARIABLES + " değişken olabilir")
        List<@NotNull @Valid Item> variables
) {

    public static final int MAX_VARIABLES = 100;

    public record Item(

            @NotBlank(message = "Değişken adı boş olamaz")
            String name,

            String value,

            boolean secret
    ) {

        // Gizli değer loglara düşmesin.
        @Override
        public String toString() {
            return "Item[name=" + name + ", secret=" + secret + "]";
        }
    }
}
