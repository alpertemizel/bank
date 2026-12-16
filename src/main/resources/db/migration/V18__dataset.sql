-- Veri seti (dataset): veriye dayalı (data-driven) test için girdi tablosu.
--
-- Aynı senaryo, tablodaki HER SATIR için bir kez çalışır; her çalıştırmaya "iterasyon" denir. Satırdaki
-- değerler adımlarda {{data.sutunAdi}} olarak kullanılır. Örnek, para transferi senaryosu için:
--
--   amount     | currency | expectedCode
--   1000       | KGS      | SUCCESS
--   0          | KGS      | INVALID_AMOUNT
--   999999999  | KGS      | INSUFFICIENT_FUNDS
--
-- Böylece "sıfır tutar", "yetersiz bakiye" gibi her durum için senaryoyu kopyalamak gerekmez.
--
-- Veri seti senaryolar gibi bir projeye ait DEĞİL (bkz. V14): bir senaryo birden çok projeye dokunabilir.
--
-- Satırlar neden ayrı bir tabloda değil de tek bir JSONB sütununda? Satırlar hep birlikte okunur ve birlikte
-- kaydedilir (tablo düzenleyicisi tamamını gönderir); tek tek sorgulanmaz. Sınır da küçük (en fazla 1000 satır).
-- Tek sütun, ayrı tablo + sıra numarası yönetmekten çok daha basit.
--
-- Düz metin saklanır: yalnızca sentetik test verisi içindir, sır KONMAZ. Uygulama adı token/şifre gibi olan
-- sütunları reddeder.
CREATE TABLE dataset (
    id           BIGSERIAL PRIMARY KEY,
    name         VARCHAR(200)  NOT NULL UNIQUE,
    description  VARCHAR(2000),
    -- Sütun adları, sırasıyla: ["amount", "currency", "expectedCode"]. JSONB nesnelerde anahtar sırasını
    -- korumadığı için sıra burada ayrıca tutulur.
    column_names JSONB         NOT NULL DEFAULT '[]',
    -- Satırlar: [{"amount": "1000", "currency": "KGS", ...}, ...]. Değerler hep metin.
    data_rows    JSONB         NOT NULL DEFAULT '[]',
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- Senaryoya bağlı veri seti (isteğe bağlı). Bağlıysa senaryo her satır için bir iterasyon çalışır.
-- Kullanılan veri seti silinemez: uygulama 409 verir, yabancı anahtar (varsayılan NO ACTION) da engeller.
ALTER TABLE scenario
    ADD COLUMN dataset_id BIGINT REFERENCES dataset (id);

CREATE INDEX scenario_dataset_idx ON scenario (dataset_id);
