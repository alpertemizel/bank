package com.demir.testhub.explorer;

import com.demir.testhub.outbound.HttpHeader;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Ekrana gidecek başlıkları ve gövdeyi maskeler.
 *
 * İki kural:
 * 1. Adı hassas olan başlıkların (Authorization, Cookie, X-API-Key...) değeri tamamen "****" olur.
 * 2. Ortamın sırrı (token/şifre) metnin herhangi bir yerinde geçerse "****" ile değiştirilir.
 *    Bazı test servisleri gelen isteği aynen geri döner ("echo"); sır bu yolla ekrana sızmasın.
 *
 * Bu, kimlik bilgisi sızıntısına karşı. Yanıttaki kart numarası (PAN) / CVV maskelemesi ayrı bir iş:
 * test geçmişi saklanmaya başladığında (4. hafta) eklenecek.
 */
class SecretMasker {

    static final String MASK = "****";

    private static final Set<String> SENSITIVE_HEADERS = Set.of(
            "authorization", "proxy-authorization", "cookie", "set-cookie",
            "x-api-key", "api-key", "x-auth-token", "x-access-token");

    // Kısa sırları metin içinde aramıyoruz: "1234" gibi bir şifre, gövdedeki alakasız sayıları da bozardı.
    // Kısa sırlar zaten 1. kuralla (başlık adına göre) maskeleniyor.
    private static final int MIN_SECRET_LENGTH_TO_REPLACE = 6;

    private final Set<String> sensitiveHeaders;
    private final List<String> secrets;

    /**
     * @param extraSensitiveHeader ortamın API_KEY başlık adı gibi ek hassas başlık (null olabilir)
     */
    SecretMasker(String extraSensitiveHeader, Collection<String> secrets) {
        Set<String> names = new HashSet<>(SENSITIVE_HEADERS);
        if (extraSensitiveHeader != null) {
            names.add(extraSensitiveHeader.toLowerCase(Locale.ROOT));
        }
        this.sensitiveHeaders = Set.copyOf(names);
        // Uzun sırları önce değiştir: biri diğerini içeriyorsa (Base64 vs şifre) parça parça bozulmasın.
        this.secrets = secrets.stream()
                .filter(s -> s != null && s.length() >= MIN_SECRET_LENGTH_TO_REPLACE)
                .sorted((a, b) -> b.length() - a.length())
                .collect(Collectors.toList());
    }

    List<HttpHeader> maskHeaders(List<HttpHeader> headers) {
        return headers.stream()
                .map(h -> new HttpHeader(h.name(),
                        sensitiveHeaders.contains(h.name().toLowerCase(Locale.ROOT)) ? MASK : maskText(h.value())))
                .toList();
    }

    String maskText(String text) {
        if (text == null) {
            return null;
        }
        String result = text;
        for (String secret : secrets) {
            result = result.replace(secret, MASK);
        }
        return result;
    }
}
