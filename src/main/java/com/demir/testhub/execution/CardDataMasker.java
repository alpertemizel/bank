package com.demir.testhub.execution;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Metindeki kart verilerini maskeler (şartname: PAN ve CVV loglarda ve yanıtlarda görünmez).
 *
 * 1. PAN (kart numarası): 13-19 haneli, Luhn kontrolünden geçen sayılar. Son 4 hane kalır,
 *    gerisi "*" olur: 4111 1111 1111 1111 → **** **** **** 1111. Boşluk/tire ayraçları korunur.
 *    - Luhn: kart numaralarının son hanesi bir sağlama hanesidir. Rastgele bir 16 haneli sayının bu
 *      kontrolden geçme olasılığı %10; böylece sipariş no, IBAN parçası gibi sayıların çoğu bozulmaz.
 *    - İlk hane 2-9 olmalı (Visa 4, Mastercard 2/5, Amex 3, Troy 9...). 1 ile başlayan 13 haneli
 *      milisaniye zaman damgaları (1765...) bu yüzden kart sanılmaz.
 * 2. CVV: adı cvv/cvc/cvv2/securityCode olan alanın 3-4 haneli değeri "***" olur. JSON'da
 *    ("cvv": "123") ve form/sorgu metninde (cvv=123) aranır. Sayıyı tek başına görmek CVV
 *    olduğunu söylemez, bu yüzden yalnızca alan adıyla birlikte yakalanır.
 *
 * Sentetik test kartları da (4111...) maskelenir: gerçeğiyle ayırt etmenin güvenli bir yolu yok.
 */
public final class CardDataMasker {

    // (?<![\d]) ve (?![\d]): sayının başında/sonunda başka rakam olmasın (daha uzun bir sayının parçası değil).
    // [ -]? : haneler arasında tek boşluk ya da tire olabilir.
    private static final Pattern PAN = Pattern.compile("(?<!\\d)[2-9](?:[ -]?\\d){12,18}(?!\\d)");

    // "cvv": "123" | "cvv":123 | cvv=123 | securityCode: '1234'. Grup 1: değere kadar olan kısım, grup 2: değer.
    // Tırnaklar kaçışlı da olabilir: \"cvv\":\"123\". Echo servisleri gönderilen JSON'u bir JSON metninin
    // içinde böyle geri döndürür; (?:\\?")? kısmı bu ters eğik çizgili tırnağı da kabul eder.
    private static final Pattern CVV = Pattern.compile(
            "(?i)(\\b(?:cvv2?|cvc2?|security_?code)(?:\\\\?\")?\\s*[:=]\\s*(?:\\\\?[\"'])?)(\\d{3,4})(?!\\d)");

    private CardDataMasker() {
    }

    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = CVV.matcher(text).replaceAll(m -> Matcher.quoteReplacement(m.group(1)) + "***");
        return PAN.matcher(result).replaceAll(m -> Matcher.quoteReplacement(maskPan(m.group())));
    }

    private static String maskPan(String candidate) {
        String digits = candidate.replaceAll("[ -]", "");
        if (!passesLuhn(digits)) {
            return candidate;
        }
        // Sondan 4 rakamı koru, öncekileri yıldızla; ayraçlar yerinde kalsın.
        StringBuilder masked = new StringBuilder(candidate.length());
        int digitsSeen = 0;
        for (int i = 0; i < candidate.length(); i++) {
            char c = candidate.charAt(i);
            if (Character.isDigit(c)) {
                digitsSeen++;
                masked.append(digitsSeen > digits.length() - 4 ? c : '*');
            } else {
                masked.append(c);
            }
        }
        return masked.toString();
    }

    /** Luhn algoritması: sağdan başlayarak her ikinci haneyi 2 ile çarp (9'dan büyükse 9 çıkar), toplam 10'un katı olmalı. */
    static boolean passesLuhn(String digits) {
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }
}
