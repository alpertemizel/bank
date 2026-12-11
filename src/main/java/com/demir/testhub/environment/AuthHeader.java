package com.demir.testhub.environment;

import java.util.List;

/**
 * Ortamın kimlik bilgisinden üretilmiş, isteğe eklenecek başlık. Ör. Authorization: Bearer abc...
 *
 * @param secrets Bu başlıktan türetilebilecek gizli değerler (token, şifre, Base64 kullanıcı:şifre).
 *                Hedef API bunları yanıtında geri yansıtırsa (ör. bir "echo" servisi) ekrana gelmeden
 *                maskelemek için kullanılır.
 */
public record AuthHeader(String name, String value, List<String> secrets) {

    public AuthHeader {
        secrets = List.copyOf(secrets);
    }

    // Sırrın çözülmüş (düz metin) hali bu nesnede. toString() loglara sızdırmasın.
    @Override
    public String toString() {
        return "AuthHeader[name=" + name + ", value=****]";
    }
}
