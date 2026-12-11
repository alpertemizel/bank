package com.demir.testhub.crypto;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SecretCipher birim testi (Spring yok). Testlerde kendi rastgele olmayan anahtarlarımızı kullanıyoruz.
 */
class SecretCipherTests {

    private static final String KEY_A = Base64.getEncoder().encodeToString(new byte[32]);          // 32 sıfır bayt
    private static final String KEY_B = Base64.getEncoder().encodeToString(filled((byte) 7));

    private final SecretCipher cipher = new SecretCipher(new CryptoProperties(KEY_A));

    @Test
    void encryptThenDecryptReturnsOriginal() {
        String secret = "eyJhbGciOiJIUzI1NiJ9.test-token-çğış";

        String stored = cipher.encrypt(secret);

        assertThat(stored).startsWith("v1:").doesNotContain(secret);
        assertThat(cipher.decrypt(stored)).isEqualTo(secret);
    }

    @Test
    void sameSecretEncryptsDifferentlyEachTime() {
        // Rastgele IV sayesinde aynı sır iki kez şifrelenince farklı sonuç çıkar.
        assertThat(cipher.encrypt("parola")).isNotEqualTo(cipher.encrypt("parola"));
    }

    @Test
    void tamperedDataCannotBeDecrypted() {
        String stored = cipher.encrypt("parola");
        byte[] bytes = Base64.getDecoder().decode(stored.substring(3));
        bytes[bytes.length - 1] ^= 1; // son baytın bir bitini değiştir
        String tampered = "v1:" + Base64.getEncoder().encodeToString(bytes);

        assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void differentKeyCannotDecrypt() {
        String stored = cipher.encrypt("parola");
        SecretCipher other = new SecretCipher(new CryptoProperties(KEY_B));

        assertThatThrownBy(() -> other.decrypt(stored))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("anahtar");
    }

    @Test
    void rejectsMissingOrWrongSizedKeyAtStartup() {
        assertThatThrownBy(() -> new SecretCipher(new CryptoProperties(null)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SecretCipher(new CryptoProperties("bm90LWJhc2U2NC0hIQ==")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bayt");
        assertThatThrownBy(() -> new SecretCipher(new CryptoProperties("%%%")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Base64");
    }

    private static byte[] filled(byte value) {
        byte[] bytes = new byte[32];
        java.util.Arrays.fill(bytes, value);
        return bytes;
    }
}
