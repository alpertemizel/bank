package com.demir.testhub.execution;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Kart verisi maskeleme kuralları. Spring/veritabanı gerektirmeyen düz birim testi, çok hızlı çalışır. */
class CardDataMaskerTests {

    @Test
    void panKeepsOnlyLastFourDigitsAndSeparators() {
        assertThat(CardDataMasker.mask("{\"pan\":\"4111111111111111\"}")).isEqualTo("{\"pan\":\"************1111\"}");
        assertThat(CardDataMasker.mask("kart 5555-5555-5555-4444 ile")).isEqualTo("kart ****-****-****-4444 ile");
        // Amex (15 hane) ve Troy (9792...) de kart.
        assertThat(CardDataMasker.mask("378282246310005")).isEqualTo("***********0005");
        assertThat(CardDataMasker.mask("9792030000000000")).isEqualTo("************0000");
    }

    @Test
    void numbersThatAreNotCardsAreKept() {
        // Luhn'dan geçmiyor.
        assertThat(CardDataMasker.mask("4111111111111112")).isEqualTo("4111111111111112");
        // Milisaniye zaman damgası (1 ile başlar).
        assertThat(CardDataMasker.mask("{\"ts\":1765627200000}")).isEqualTo("{\"ts\":1765627200000}");
        // Kısa sayılar ve daha uzun bir sayının parçası olan haneler.
        assertThat(CardDataMasker.mask("id=123456789012")).isEqualTo("id=123456789012");
        assertThat(CardDataMasker.mask("41111111111111110000000")).isEqualTo("41111111111111110000000");
    }

    @Test
    void cvvIsMaskedOnlyNextToItsFieldName() {
        assertThat(CardDataMasker.mask("{\"cvv\": \"123\", \"amount\": \"123\"}"))
                .isEqualTo("{\"cvv\": \"***\", \"amount\": \"123\"}");
        assertThat(CardDataMasker.mask("{\"CVC2\":4567}")).isEqualTo("{\"CVC2\":***}");
        assertThat(CardDataMasker.mask("pan=x&cvv=999&security_code=1234"))
                .isEqualTo("pan=x&cvv=***&security_code=***");
        assertThat(CardDataMasker.mask("{\"securityCode\": '321'}")).isEqualTo("{\"securityCode\": '***'}");
        // Echo servisi: gönderilen JSON, yanıtta bir JSON metninin içinde kaçışlı tırnaklarla döner.
        assertThat(CardDataMasker.mask("{\"data\": \"{\\\"cvv\\\":\\\"123\\\"}\"}"))
                .isEqualTo("{\"data\": \"{\\\"cvv\\\":\\\"***\\\"}\"}");
    }

    @Test
    void nullAndEmptyAreReturnedAsIs() {
        assertThat(CardDataMasker.mask(null)).isNull();
        assertThat(CardDataMasker.mask("")).isEmpty();
    }
}
