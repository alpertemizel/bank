-- Faz 4b: "Sorgula" (Poll Until) adımı.
--
-- POLL  bir GET testini, verilen koşul doğru çıkana kadar aralıklarla tekrar çalıştırır.
--       Ör. ödeme asenkron işleniyor: GET /payments/{id} yanıtındaki status COMPLETED olana kadar her 2 sn sor,
--       en fazla 60 sn. Sabit "Bekle" adımından farkı: işlem 1 sn'de biterse 1 sn beklenir, 50 sn'de biterse 50 sn.
--
-- until_condition  formül; doğru (true) olunca sorgulama biter ve testin doğrulamalarına bakılır.
--                  Ör. {{steps.odemeDurumu.status}} == 'COMPLETED'
-- poll_interval_ms iki sorgu arasındaki bekleme
-- poll_timeout_ms  en uzun toplam süre; dolarsa adım son yanıtla KALIR
--
-- Sorgula adımı da bir test çalıştırır: test_case_id dolu. Testin yöntemi GET/HEAD/OPTIONS olmalı (veriyi
-- değiştiren bir istek tekrar tekrar gönderilmez); bu kural uygulamada, çünkü yöntem test_case tablosunda.

ALTER TABLE scenario_step
    ADD COLUMN until_condition  VARCHAR(1000),
    ADD COLUMN poll_interval_ms INTEGER,
    ADD COLUMN poll_timeout_ms  INTEGER;

-- CHECK kısıtları değiştirilemez; eskisi kaldırılıp yeni tür eklenmiş hali yeniden kurulur.
ALTER TABLE scenario_step
    DROP CONSTRAINT scenario_step_type_check,
    DROP CONSTRAINT scenario_step_shape_check;

ALTER TABLE scenario_step
    ADD CONSTRAINT scenario_step_type_check CHECK (step_type IN ('REQUEST', 'DELAY', 'SET_VARIABLE', 'POLL')),
    -- Her tür yalnızca kendi alanlarını doldurur (bkz. V20). Test adımı ve sorgula adımı test çalıştırır; sorgulamanın
    -- üç alanı birlikte dolu ya da birlikte boş.
    ADD CONSTRAINT scenario_step_shape_check CHECK (
        (step_type IN ('REQUEST', 'POLL')) = (test_case_id IS NOT NULL)
        AND (step_type = 'DELAY') = (delay_ms IS NOT NULL)
        AND (step_type = 'SET_VARIABLE') = (assignments IS NOT NULL)
        AND (step_type = 'POLL') = (until_condition IS NOT NULL)
        AND (step_type = 'POLL') = (poll_interval_ms IS NOT NULL)
        AND (step_type = 'POLL') = (poll_timeout_ms IS NOT NULL)
    ),
    -- Aralık en az 1 sn (hedef sistemi saniyede birden fazla sorguyla yormamak için), toplam süre en fazla 5 dk ve
    -- aralıktan kısa olamaz. Aralığın üst sınırı (60 sn) uygulamada.
    ADD CONSTRAINT scenario_step_poll_check CHECK (
        poll_interval_ms IS NULL
        OR (poll_interval_ms >= 1000 AND poll_timeout_ms >= poll_interval_ms AND poll_timeout_ms <= 300000)
    );
