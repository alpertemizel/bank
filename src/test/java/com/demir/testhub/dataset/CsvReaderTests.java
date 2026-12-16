package com.demir.testhub.dataset;

import com.demir.testhub.common.BadRequestException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CSV okuyucunun birim testi. Spring ve veritabanı gerekmez: CsvReader saf bir Java sınıfı, bu yüzden
 * bu testler milisaniyeler içinde çalışır.
 */
class CsvReaderTests {

    @Test
    void readsCommaSeparatedRows() {
        assertThat(CsvReader.read("amount,currency\n1000,KGS\n0,KGS\n"))
                .containsExactly(List.of("amount", "currency"), List.of("1000", "KGS"), List.of("0", "KGS"));
    }

    @Test
    void detectsSemicolonAndTabDelimiters() {
        // Türkçe Excel CSV'yi ";" ile kaydeder; virgül değerin parçası (ondalık ayracı) olarak kalır.
        assertThat(CsvReader.read("amount;currency\n10,50;KGS"))
                .containsExactly(List.of("amount", "currency"), List.of("10,50", "KGS"));
        assertThat(CsvReader.read("a\tb\n1\t2"))
                .containsExactly(List.of("a", "b"), List.of("1", "2"));
    }

    @Test
    void quotedFieldsKeepDelimitersQuotesAndLineBreaks() {
        String csv = "name,note\n\"Ankara, Çankaya\",\"5\"\" ekran\"\n\"iki\nsatır\",x";
        assertThat(CsvReader.read(csv)).containsExactly(
                List.of("name", "note"),
                List.of("Ankara, Çankaya", "5\" ekran"),
                List.of("iki\nsatır", "x"));
    }

    @Test
    void handlesWindowsLineEndingsBomEmptyFieldsAndBlankLines() {
        String csv = "﻿a,b,c\r\n1,,3\r\n\r\n,2,\r\n";
        assertThat(CsvReader.read(csv)).containsExactly(
                List.of("a", "b", "c"),
                List.of("1", "", "3"),
                List.of("", "2", ""));
    }

    @Test
    void lastRowWithoutLineBreakIsRead() {
        assertThat(CsvReader.read("a\n1")).containsExactly(List.of("a"), List.of("1"));
    }

    @Test
    void unclosedQuoteIsRejectedWithItsLine() {
        assertThatThrownBy(() -> CsvReader.read("a,b\n1,\"açık\n2,3"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("2. satırda");
    }
}
