-- Faz 7: adım girdisi eşlemesi.
--
-- Bir test adımında testin kullandığı değişkenlere o adıma özel değer verilir:
--   [{"name": "hesapNo", "value": "{{steps.hesaplar.accountId}}"}]
-- Böylece aynı test farklı senaryolarda farklı kaynaklardan (önceki adımın çıktısı, veri seti sütunu, sabit değer)
-- beslenebilir. Yalnızca test çalıştıran adımlarda (REQUEST, POLL) olur; boşsa NULL.

ALTER TABLE scenario_step
    ADD COLUMN inputs JSONB,
    ADD CONSTRAINT scenario_step_inputs_check CHECK (inputs IS NULL OR step_type IN ('REQUEST', 'POLL'));
