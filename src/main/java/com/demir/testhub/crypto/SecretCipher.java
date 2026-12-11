package com.demir.testhub.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Token ve şifreleri veritabanına yazmadan önce şifreler, okurken çözer.
 *
 * Algoritma: AES-256-GCM.
 * - AES: simetrik şifreleme; aynı anahtar hem şifreler hem çözer.
 * - GCM: şifrelemenin yanında 16 baytlık bir doğrulama etiketi (tag) üretir. Veritabanındaki şifreli
 *   metinle biri oynarsa çözme sırasında bu etiket tutmaz ve hata alırız; bozuk veri sessizce dönmez.
 * - IV (nonce): her şifrelemede rastgele üretilen 12 bayt. Aynı şifre iki kez şifrelense bile sonuç
 *   farklı olur; böylece veritabanına bakan biri "bu iki ortamın şifresi aynı" diyemez.
 *   IV gizli değildir, şifreli metnin başına eklenip saklanır. Ama aynı anahtarla İKİ KEZ
 *   kullanılmamalıdır; bu yüzden her seferinde SecureRandom ile yeniden üretiyoruz.
 *
 * Saklanan biçim: "v1:" + Base64(IV + şifreli metin + etiket).
 * "v1:" ön eki ileride anahtar ya da algoritma değişirse eski kayıtları tanıyabilmek için.
 */
@Component
public class SecretCipher {

    private static final Logger log = LoggerFactory.getLogger(SecretCipher.class);

    private static final String PREFIX = "v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    // application.yml'daki yalnızca yerel geliştirme için konmuş anahtar. Bu anahtar git'te olduğu
    // için gizli sayılmaz; sunucuda kullanılırsa uyarı basıyoruz.
    private static final String DEV_KEY = "sSdruC0Q57w5vf0Q5gTo5W6zvPEsQFKpOvz+DiKpU2I=";

    private final SecretKey key;
    // SecureRandom: tahmin edilemeyen (kriptografik) rastgele sayı üretir. java.util.Random bunun için uygun değildir.
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(CryptoProperties properties) {
        String base64Key = properties.key();
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalStateException("testhub.crypto.key ayarlanmamış (TESTHUB_CRYPTO_KEY ortam değişkeni)");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("testhub.crypto.key geçerli bir Base64 metni değil");
        }
        if (bytes.length != 32) {
            throw new IllegalStateException("testhub.crypto.key 32 bayt (256 bit) olmalı, şu an " + bytes.length);
        }
        if (DEV_KEY.equals(base64Key.trim())) {
            log.warn("Yerel geliştirme şifreleme anahtarı kullanılıyor. Sunucularda TESTHUB_CRYPTO_KEY ayarlanmalı.");
        }
        this.key = new SecretKeySpec(bytes, "AES");
    }

    public String encrypt(String plainText) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));

            // ByteBuffer: bayt dizilerini art arda eklemenin kolay yolu. Sonuç: [IV][şifreli metin + etiket]
            byte[] combined = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (GeneralSecurityException e) {
            // Mesaja şifrelenen metni KOYMUYORUZ: hata loglanırsa sır sızmasın.
            throw new IllegalStateException("Şifreleme başarısız", e);
        }
    }

    public String decrypt(String stored) {
        if (stored == null || !stored.startsWith(PREFIX)) {
            throw new IllegalStateException("Tanınmayan şifreli veri biçimi");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (combined.length <= IV_BYTES) {
                throw new IllegalStateException("Şifreli veri bozuk");
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            // İlk 12 bayt IV, geri kalanı şifreli metin + etiket.
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, combined, 0, IV_BYTES));
            byte[] plain = cipher.doFinal(combined, IV_BYTES, combined.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw new IllegalStateException("Şifreli veri çözülemedi: anahtar farklı ya da veri değiştirilmiş", e);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Şifreli veri çözülemedi", e);
        }
    }
}
