package com.demir.mockbank.admin;

/**
 * Mock bankanın davranış modu. TestHub'ın hata senaryolarını istendiği anda göstermek için:
 * gerçek bir servisin bozulmasını beklemek yerine modu değiştiririz.
 */
public enum Mode {

    /** Her şey normal. */
    NORMAL("Normal çalışma"),

    /**
     * API sözleşmesi değişmiş gibi davranır: hesap yanıtlarında "accountNumber" alanı "number" olur,
     * "currency" metin yerine nesne olur ({"code": "KGS"}). TestHub'ın regresyon kontrolü bunu yakalar.
     */
    V2("Sözleşme değişti: hesap yanıtları farklı biçimde (regresyon gösterimi)"),

    /**
     * Transfer oluşturma ve onaylama işlemi YAPILIR ama yanıt geç gelir. TestHub zaman aşımına uğrar ve
     * işlemin olup olmadığını bilemez: sonuç BELİRSİZ olur (finansal POST otomatik tekrarlanmaz).
     */
    SLOW("Transfer oluşturma/onaylama yanıtı gecikir (BELİRSİZ sonuç gösterimi)"),

    /**
     * /api altındaki GET isteklerinin her ilki 503 + Retry-After: 1 döner, tekrarı başarılı olur.
     * TestHub'ın güvenli tekrar deneme ayarını göstermek için.
     */
    FLAKY("GET istekleri dönüşümlü olarak 503 döner (tekrar deneme gösterimi)");

    private final String description;

    Mode(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}
