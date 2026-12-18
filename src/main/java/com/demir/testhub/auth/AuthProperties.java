package com.demir.testhub.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * application.yml'daki "testhub.auth" bölümü: sunucuya kurulumda ilk sistem yöneticisi (bkz. InitialAdmin).
 *
 * @param adminPassword boşsa kullanıcı oluşturulmaz; ilk yönetici kurulum ekranından eklenir
 */
@ConfigurationProperties("testhub.auth")
public record AuthProperties(String adminUsername, String adminPassword) {

    // Şifre loglara düşmesin.
    @Override
    public String toString() {
        return "AuthProperties[adminUsername=" + adminUsername + "]";
    }
}
