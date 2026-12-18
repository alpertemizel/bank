package com.demir.testhub.scenario;

/**
 * Adım girdisi eşlemesi (Faz 7): testin kullandığı bir değişkene BU ADIMDA nereden değer verileceği.
 *
 * Örnek: "Transfer oluştur" testi gövdesinde {{hesapNo}} kullanıyor. Senaryoda bu adım için
 *   {"name": "hesapNo", "value": "{{steps.hesaplar.accountId}}"}
 * yazılınca test, önceki adımın çektiği hesap numarasıyla çalışır. Aynı test başka bir senaryoda
 * {"name": "hesapNo", "value": "{{data.hesap}}"} ile veri setinden beslenebilir; testin kendisi değişmez.
 *
 * Değer bir ŞABLONDUR (formül değil): "{{data.hesap}}" (tek başına bir değişken → değerin kendi türü, ör. sayı),
 * "ACC-{{data.no}}" (metin) ya da sabit "ACC-1001". Eşleme yalnızca o adımda geçerlidir; sonraki adımlar {{hesapNo}}'yu
 * görmez (görmeleri gerekiyorsa kendi eşlemeleri olur).
 *
 * @param name  testin kullandığı düz değişken adı ({{hesapNo}} → "hesapNo")
 * @param value değerin şablonu
 */
public record StepInput(String name, String value) {
}
