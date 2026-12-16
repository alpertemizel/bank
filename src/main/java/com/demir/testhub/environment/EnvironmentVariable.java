package com.demir.testhub.environment;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Bir ortamın değişkeni (V19, environment_variable tablosunun bir satırı). Testlerde {{env.ad}} (gizli değilse) ya
 * da {{secret.ad}} (gizliyse) olarak kullanılır.
 *
 * @Embeddable: kendi kimliği (id) olmayan, bir entity'nin (Environment) parçası olarak saklanan değer. record
 * olabilir: değişmez (immutable); bir değeri değiştirmek, yerine yenisini koymak demek.
 *
 * @param value secret = false ise düz değer; secret = true ise SecretCipher ile şifrelenmiş hali ("v1:...").
 *              Düz gizli değer bu nesnede hiç durmaz; şifreleme/çözme EnvironmentVariableService'te.
 */
@Embeddable
public record EnvironmentVariable(

        @Column(nullable = false, length = 64)
        String name,

        @Column(nullable = false)
        boolean secret,

        @Column(nullable = false, columnDefinition = "text")
        String value
) {

    // Değer loglara düşmesin: record'un kendiliğinden ürettiği toString değeri de yazardı.
    @Override
    public String toString() {
        return "EnvironmentVariable[name=" + name + ", secret=" + secret + "]";
    }
}
