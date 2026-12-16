package com.demir.testhub.variable;

import java.util.regex.Pattern;

/**
 * Adı bunlardan birini içeren değişkenler sır sayılır: değeri ekranda gösterilmez, metinde maskelenir, düz metin
 * saklanan yerlere (senaryo varsayılanları, veri setleri, gizli olmayan ortam değişkenleri) yazılmaz.
 * Ör. accessToken, dbPassword, apiKey, steps.login.accessToken. {{secret.x}} adında "secret" geçtiği için hep sırdır.
 */
public final class SecretNames {

    private static final Pattern SECRET_NAME =
            Pattern.compile("(?i)(token|password|passwd|secret|api_?key|credential|cvv)");

    private SecretNames() {
    }

    public static boolean isSecret(String name) {
        return SECRET_NAME.matcher(name).find();
    }
}
