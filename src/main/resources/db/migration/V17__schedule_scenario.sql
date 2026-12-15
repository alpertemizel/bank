-- Zamanlama artık bir takım YA DA bir senaryo çalıştırabilir.
--
-- Neden? Takımdaki testler birbirinden bağımsızdır; bir testin yanıttan çektiği değişken (ör. petId) sonraki
-- teste geçmez. "Oluştur → sat → sil" gibi zincirleme akışlar senaryodur ve onların da gece otomatik
-- çalışabilmesi gerekir.
--
-- suite_id ile scenario_id'den TAM OLARAK BİRİ dolu olmalı (CHECK). Eski zamanlamaların hepsi takımdır.
-- Senaryo silinemez (uygulama 409 verir); CASCADE yalnızca iç silmelerin sırası için (bkz. V13__run_schedule.sql).
ALTER TABLE run_schedule ALTER COLUMN suite_id DROP NOT NULL;

ALTER TABLE run_schedule
    ADD COLUMN scenario_id BIGINT REFERENCES scenario (id) ON DELETE CASCADE;

-- "<>" iki mantıksal değerde "farklı mı?" demek: biri NULL, diğeri dolu olmalı.
ALTER TABLE run_schedule
    ADD CONSTRAINT run_schedule_target_check CHECK ((suite_id IS NULL) <> (scenario_id IS NULL));

CREATE INDEX run_schedule_scenario_idx ON run_schedule (scenario_id);
