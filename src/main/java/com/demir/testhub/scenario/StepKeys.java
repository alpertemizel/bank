package com.demir.testhub.scenario;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.testcase.Variables;

import java.util.Locale;
import java.util.Set;

/**
 * Adım anahtarı kuralları ve testin adından anahtar önerme.
 *
 * Anahtar bir değişken adı gibi olmalı ({{steps.anahtar.x}} içinde kullanılır): harf ya da _ ile başlar; harf,
 * rakam ve _ içerir. Senaryoda tekildir; büyük/küçük harf farkı da sayılmaz ("Login" ve "login" karışır).
 *
 * Öneri: "Token al" → "tokenAl", "Ödeme oluştur" → "odemeOlustur" (Türkçe harfler İngilizce karşılığına,
 * kelimeler camelCase). Ekran da aynı kuralla öneriyor (frontend/src/components/runVariables.ts).
 */
final class StepKeys {

    private static final int MAX_LENGTH = 64;

    private StepKeys() {
    }

    /** Kullanıcının yazdığı anahtar geçerli mi? Değilse 400. */
    static void check(String key, int position) {
        if (!Variables.NAME.matcher(key).matches()) {
            throw new BadRequestException(position + ". adımın anahtarı geçersiz: '" + key + "'. Harf ya da _ ile "
                    + "başlamalı; yalnızca İngilizce harf, rakam ve _ içermeli (ör. login, createTransfer).");
        }
    }

    /**
     * Testin adından, alınmamış bir anahtar. Alınmışsa sonuna 2, 3... eklenir: "tokenAl", "tokenAl2".
     *
     * @param taken senaryoda kullanılan anahtarlar, KÜÇÜK harfle
     */
    static String suggest(String testName, Set<String> taken) {
        String base = fromName(testName);
        String key = base;
        for (int n = 2; taken.contains(key.toLowerCase(Locale.ROOT)); n++) {
            String suffix = String.valueOf(n);
            key = base.substring(0, Math.min(base.length(), MAX_LENGTH - suffix.length())) + suffix;
        }
        return key;
    }

    static String fromName(String name) {
        StringBuilder key = new StringBuilder();
        // Harf/rakam dışındaki her şey (boşluk, tire, "/") kelime ayırıcı. "GET pet by ID" → [GET, pet, by, ID]
        for (String word : ascii(name).split("[^A-Za-z0-9]+")) {
            if (word.isEmpty()) {
                continue;
            }
            // Tamamı büyük harf olan kelime (GET, ID) önce küçültülür; yoksa "gETPet" gibi bir şey çıkardı.
            String w = word.equals(word.toUpperCase(Locale.ROOT)) ? word.toLowerCase(Locale.ROOT) : word;
            // İlk kelime küçük harfle, sonrakiler büyük harfle başlar (camelCase): getPetById.
            char first = key.isEmpty() ? Character.toLowerCase(w.charAt(0)) : Character.toUpperCase(w.charAt(0));
            key.append(first).append(w, 1, w.length());
        }
        // Rakamla başlıyorsa (ör. "3D Secure") ya da hiç harf yoksa başına "step".
        if (key.isEmpty() || Character.isDigit(key.charAt(0))) {
            key.insert(0, key.isEmpty() ? "step" : "step_");
        }
        return key.length() > MAX_LENGTH ? key.substring(0, MAX_LENGTH) : key.toString();
    }

    private static String ascii(String text) {
        StringBuilder result = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            result.append(switch (c) {
                case 'ç' -> 'c';
                case 'Ç' -> 'C';
                case 'ğ' -> 'g';
                case 'Ğ' -> 'G';
                case 'ı' -> 'i';
                case 'İ' -> 'I';
                case 'ö' -> 'o';
                case 'Ö' -> 'O';
                case 'ş' -> 's';
                case 'Ş' -> 'S';
                case 'ü' -> 'u';
                case 'Ü' -> 'U';
                default -> c;
            });
        }
        return result.toString();
    }
}
