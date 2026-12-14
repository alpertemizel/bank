-- Regresyon kontrolü: bir testin yanıtı, aynı testin aynı ortamdaki "referans" (baseline) yanıtıyla
-- karşılaştırılır. Eksik alan, değişen değer, değişen tür ya da durum kodu farkı = regresyon.
--
-- Test case'te isteğe bağlı (varsayılan kapalı): her yanıtta değişen alanlar (id, zaman damgası...)
-- yüzünden her test karşılaştırmaya uygun değil. Bu alanlar regression_ignore_paths ile hariç tutulur:
--   ["$.id", "$.createdAt", "$.items[*].traceId"]
ALTER TABLE test_case
    ADD COLUMN regression_enabled      BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN regression_ignore_paths JSONB   NOT NULL DEFAULT '[]';

-- Referans yanıt: (test, ortam) başına en fazla bir tane. Ortamlar arasında veri farklı olabileceği için
-- DEV'in referansı UAT'ı bağlamaz.
--
-- Yanıtın kendisi KOPYALANIR (run_record'a yabancı anahtar değil): geçmiş kayıtları saklama süresi dolunca
-- silinir, referans silinmemeli. source_run_id yalnızca bilgi amaçlı ("hangi çalıştırmadan alındı"),
-- o kayıt silinse de bu satır durur. Gövde, geçmişteki gibi maskelenmiş haliyle saklanır.
CREATE TABLE regression_baseline (
    id             BIGSERIAL PRIMARY KEY,
    test_case_id   BIGINT      NOT NULL REFERENCES test_case (id) ON DELETE CASCADE,
    environment_id BIGINT      NOT NULL REFERENCES environment (id) ON DELETE CASCADE,
    status         INT         NOT NULL,
    content_type   VARCHAR(200),
    body           TEXT,
    source_run_id  BIGINT,
    captured_at    TIMESTAMPTZ NOT NULL,
    UNIQUE (test_case_id, environment_id)
);

CREATE INDEX regression_baseline_environment_idx ON regression_baseline (environment_id);
