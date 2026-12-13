package com.demir.testhub.execution;

import com.demir.testhub.outbound.HttpHeader;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Ekrana gidecek başlıkları ve gövdeyi maskeler.
 *
 * Üç kural:
 * 1. Adı hassas olan başlıkların (Authorization, Cookie, X-API-Key...) değeri tamamen "****" olur.
 * 2. Ortamın sırrı (token/şifre) ve token gibi görünen test değişkenleri metnin herhangi bir yerinde
 *    geçerse "****" ile değiştirilir.
 *    Bazı test servisleri gelen isteği aynen geri döner ("echo"); sır bu yolla ekrana sızmasın.
 *
 * 3. Kart numarası (PAN) ve CVV maskelenir (bkz. CardDataMasker). Ekrana giden ve çalıştırma geçmişine
 *    yazılan her metin buradan geçtiği için veritabanında da maskesiz kart verisi durmaz.
 */
public class SecretMasker {

    public static final String MASK = "****";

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
    public SecretMasker(String extraSensitiveHeader, Collection<String> secrets) {
        Set<String> names = new HashSet<>(SENSITIVE_HEADERS);
        if (extraSensitiveHeader != null) {
            names.add(extraSensitiveHeader.toLowerCase(Locale.ROOT));
        }
        this.sensitiveHeaders = Set.copyOf(names);
        this.secrets = sortedSecrets(secrets);
    }

    private SecretMasker(Set<String> sensitiveHeaders, List<String> secrets) {
        this.sensitiveHeaders = sensitiveHeaders;
        this.secrets = secrets;
    }

    /**
     * Aynı kurallar + ek sırlar. Ör. test yanıtından çekilen bir access token: yanıt gövdesinde de
     * görünmesin diye gövde maskelenmeden önce eklenir. Mevcut nesne değişmez, yenisi döner.
     */
    public SecretMasker withSecrets(Collection<String> moreSecrets) {
        List<String> all = new ArrayList<>(secrets);
        all.addAll(moreSecrets);
        return new SecretMasker(sensitiveHeaders, sortedSecrets(all));
    }

    // Uzun sırları önce değiştir: biri diğerini içeriyorsa (Base64 vs şifre) parça parça bozulmasın.
    private static List<String> sortedSecrets(Collection<String> secrets) {
        return secrets.stream()
                .filter(s -> s != null && s.length() >= MIN_SECRET_LENGTH_TO_REPLACE)
                .distinct()
                .sorted((a, b) -> b.length() - a.length())
                .collect(Collectors.toList());
    }

    public List<HttpHeader> maskHeaders(List<HttpHeader> headers) {
        return headers.stream()
                .map(h -> new HttpHeader(h.name(),
                        sensitiveHeaders.contains(h.name().toLowerCase(Locale.ROOT)) ? MASK : maskText(h.value())))
                .toList();
    }

    public String maskText(String text) {
        if (text == null) {
            return null;
        }
        String result = text;
        for (String secret : secrets) {
            result = result.replace(secret, MASK);
        }
        return CardDataMasker.mask(result);
    }
}
