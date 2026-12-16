package com.demir.testhub.dataset;

import com.demir.testhub.common.BadRequestException;

import java.util.ArrayList;
import java.util.List;

/**
 * Küçük bir CSV okuyucu (RFC 4180): metni kayıtlara (satırlara), kayıtları alanlara böler.
 *
 * Desteklenenler:
 * - Ayraç kendiliğinden bulunur: virgül, noktalı virgül ya da sekme. Türkçe Excel CSV'yi ";" ile kaydeder.
 * - Tırnaklı alan: "Ankara, Çankaya" içindeki virgül ayraç sayılmaz; alan içinde satır sonu da olabilir.
 *   Tırnağın kendisi iki tırnakla yazılır: "5"" ekran" → 5" ekran.
 * - Windows (\r\n) ve Unix (\n) satır sonları; Excel'in dosya başına koyduğu BOM karakteri atlanır.
 * - Boş satırlar atlanır.
 *
 * Neden kütüphane değil? İhtiyaç küçük ve kuralları tam bilinen bir biçim; ~80 satırlık bir okuyucu yeni bir
 * bağımlılıktan daha kolay okunur ve test edilir.
 */
final class CsvReader {

    private static final char QUOTE = '"';
    // Excel'in UTF-8 dosyaların başına koyduğu görünmez "Byte Order Mark" karakteri.
    private static final char BOM = '﻿';

    private CsvReader() {
    }

    static List<List<String>> read(String content) {
        String text = !content.isEmpty() && content.charAt(0) == BOM ? content.substring(1) : content;
        char delimiter = detectDelimiter(text);

        List<List<String>> records = new ArrayList<>();
        List<String> record = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        int line = 1;
        int quoteStartLine = 0;

        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == QUOTE) {
                    // İki tırnak yan yana: alanın içinde tek bir tırnak karakteri.
                    if (i + 1 < text.length() && text.charAt(i + 1) == QUOTE) {
                        field.append(QUOTE);
                        i += 2;
                        continue;
                    }
                    inQuotes = false;
                } else {
                    if (c == '\n') {
                        line++;
                    }
                    field.append(c);
                }
                i++;
                continue;
            }
            if (c == QUOTE && field.isEmpty()) {
                inQuotes = true;
                quoteStartLine = line;
            } else if (c == delimiter) {
                record.add(field.toString());
                field.setLength(0);
            } else if (c == '\r' || c == '\n') {
                record.add(field.toString());
                field.setLength(0);
                addRecord(records, record);
                record = new ArrayList<>();
                // \r\n tek bir satır sonu.
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                line++;
            } else {
                field.append(c);
            }
            i++;
        }
        if (inQuotes) {
            throw new BadRequestException("CSV'de kapanmamış tırnak var (" + quoteStartLine + ". satırda başlıyor).");
        }
        // Dosya satır sonuyla bitmiyorsa son kayıt hâlâ elde.
        if (!field.isEmpty() || !record.isEmpty()) {
            record.add(field.toString());
            addRecord(records, record);
        }
        return records;
    }

    /** Boş satır (tek ve boş alanlı kayıt) eklenmez. */
    private static void addRecord(List<List<String>> records, List<String> record) {
        if (!(record.size() == 1 && record.getFirst().isEmpty())) {
            records.add(record);
        }
    }

    /** İlk satırda (başlıkta) tırnak dışında en çok geçen ayraç. Hiçbiri yoksa virgül (tek sütun). */
    static char detectDelimiter(String text) {
        int commas = 0;
        int semicolons = 0;
        int tabs = 0;
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == QUOTE) {
                inQuotes = !inQuotes;
            } else if (!inQuotes) {
                if (c == '\n' || c == '\r') {
                    break;
                }
                switch (c) {
                    case ',' -> commas++;
                    case ';' -> semicolons++;
                    case '\t' -> tabs++;
                    default -> { }
                }
            }
        }
        if (semicolons > commas && semicolons >= tabs) {
            return ';';
        }
        if (tabs > commas && tabs > semicolons) {
            return '\t';
        }
        return ',';
    }
}
