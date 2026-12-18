package com.demir.testhub.user;

import com.demir.testhub.common.BadRequestException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Şifre kuralları ve özeti (hash).
 *
 * Özet: şifreden hesaplanan ama geri çevrilemeyen metin. Girişte yazılan şifrenin özeti saklananla karşılaştırılır;
 * veritabanı çalınsa bile şifreler okunamaz. bcrypt bilerek yavaştır, tek tek deneyerek bulmayı zorlaştırır.
 *
 * Kural yalnızca uzunluk: "büyük harf + rakam + sembol" zorunluluğu güvenliği az artırıp tahmin edilebilir
 * kalıplara ("Sifre123!") iter (NIST SP 800-63B).
 */
@Component
public class Passwords {

    public static final int MIN_LENGTH = 12;
    /** bcrypt yalnızca ilk 72 baytı okur; fazlası sessizce yok sayılırdı. */
    private static final int MAX_BYTES = 72;

    private final PasswordEncoder encoder;
    private final String dummyHash;

    public Passwords(PasswordEncoder encoder) {
        this.encoder = encoder;
        this.dummyHash = encoder.encode("olmayan-kullanici");
    }

    /** Kurallara uyan şifrenin özetini döner; uymuyorsa 400. */
    public String hash(String password, String username) {
        if (password.length() < MIN_LENGTH) {
            throw new BadRequestException("Şifre en az " + MIN_LENGTH + " karakter olmalı");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new BadRequestException("Şifre çok uzun (en fazla " + MAX_BYTES + " bayt)");
        }
        if (password.toLowerCase(Locale.ROOT).contains(username)) {
            throw new BadRequestException("Şifre kullanıcı adını içermemeli");
        }
        return encoder.encode(password);
    }

    /**
     * @param user null: böyle bir kullanıcı yok. Yine de bir özet hesaplanır; yoksa yanıtın daha hızlı gelmesinden
     *             hangi kullanıcı adlarının var olduğu anlaşılırdı.
     */
    public boolean matches(String password, AppUser user) {
        boolean matches = encoder.matches(password, user == null ? dummyHash : user.getPasswordHash());
        return user != null && matches;
    }
}
