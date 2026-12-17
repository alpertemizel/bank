-- Faz 3b: senaryo adımlarının türü, görünen adı ve koşulu.
--
-- Şimdiye kadar her adım bir testti (bir HTTP isteği). Artık üç tür var:
--   REQUEST       bir test çalıştırır (test_case_id dolu) — mevcut adımların hepsi bu türden
--   DELAY         belirtilen süre bekler (delay_ms dolu), ör. asenkron işlemin sonuçlanmasını beklemek için
--   SET_VARIABLE  formüllerle değişken hesaplar (assignments dolu), ör. beklenenBakiye = önceki − tutar
--
-- step_name     ekranda görünen ad (isteğe bağlı); boşsa testin adı / türün adı gösterilir
-- run_condition formül; doğru (true) değilse adım çalışmaz, ATLANIR ("koşul sağlanmadı").
--               Boşsa (NULL) adım her zaman çalışır: mevcut senaryoların davranışı değişmez.
--               ("condition" bazı veritabanlarında ayrılmış sözcük olduğu için sütun adı run_condition.)
-- assignments   JSON dizi: [{"name": "beklenenBakiye", "formula": "{{steps.once.bakiye}} - {{data.tutar}}"}]

ALTER TABLE scenario_step
    -- DEFAULT 'REQUEST': mevcut satırlar (hepsi test adımı) bu değeri alır. Hemen ardından varsayılan kaldırılır;
    -- yeni satırlarda türü uygulama yazmalı, unutulursa INSERT hata versin.
    ADD COLUMN step_type     VARCHAR(20) NOT NULL DEFAULT 'REQUEST',
    ADD COLUMN step_name     VARCHAR(200),
    ADD COLUMN run_condition VARCHAR(1000),
    ADD COLUMN delay_ms      INTEGER,
    ADD COLUMN assignments   JSONB;

ALTER TABLE scenario_step ALTER COLUMN step_type DROP DEFAULT;

-- Bekleme ve değişken atama adımlarının testi yok.
ALTER TABLE scenario_step ALTER COLUMN test_case_id DROP NOT NULL;

ALTER TABLE scenario_step
    ADD CONSTRAINT scenario_step_type_check CHECK (step_type IN ('REQUEST', 'DELAY', 'SET_VARIABLE')),
    -- Her tür yalnızca kendi alanını doldurur: test adımında test, beklemede süre, atamada formüller.
    -- (a = b) iki tarafı da true/false olan bir eşitlik: "tür REQUEST ise test dolu, değilse boş" demek.
    ADD CONSTRAINT scenario_step_shape_check CHECK (
        (step_type = 'REQUEST') = (test_case_id IS NOT NULL)
        AND (step_type = 'DELAY') = (delay_ms IS NOT NULL)
        AND (step_type = 'SET_VARIABLE') = (assignments IS NOT NULL)
    ),
    -- Üst sınır (60 sn) uygulamada; burada yalnızca anlamsız değerler engellenir.
    ADD CONSTRAINT scenario_step_delay_check CHECK (delay_ms IS NULL OR delay_ms > 0);
