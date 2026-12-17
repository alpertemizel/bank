-- Faz 4c: temizlik adımları.
--
-- Senaryonun adımları iki bölümde:
--   MAIN     ana adımlar: senaryonun asıl işi. Biri kalırsa kalan ana adımlar çalışmaz.
--   CLEANUP  temizlik adımları: Java'daki finally bloğu gibi, ana adımlar nasıl biterse bitsin (geçti, bir adım kaldı,
--            sonuç belirsiz, süre sınırı doldu) en sonda çalışır. Ör. senaryonun oluşturduğu test ödemesini siler.
--            Biri kalırsa senaryonun sonucu değişmez, yalnızca uyarı verilir.
--
-- Mevcut adımların hepsi ana adım (DEFAULT 'MAIN'). Temizlik adımlarının ana adımlardan SONRA gelmesi uygulamada
-- denetlenir: CHECK kısıtı yalnızca tek bir satıra bakabilir, satırlar arasındaki sırayı (position) göremez.

ALTER TABLE scenario_step
    ADD COLUMN phase VARCHAR(10) NOT NULL DEFAULT 'MAIN',
    ADD CONSTRAINT scenario_step_phase_check CHECK (phase IN ('MAIN', 'CLEANUP'));
