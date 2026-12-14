-- Zamanlanmış çalıştırma: bir test takımını belirli bir ortamda, cron ifadesine göre otomatik çalıştırır
-- (ör. "PayHub regresyonu her gece 02:00'de DEV'de"). Sonuçlar normal çalıştırmalar gibi run_record'a yazılır.
--
-- Zamanlayıcı tablodan çalışır: next_run_at'i gelmiş ve açık (enabled) olan satırları alır, takımı çalıştırır,
-- next_run_at'i bir sonraki zamana ilerletir. Zaman bilgisi veritabanında durduğu için uygulama yeniden
-- başlasa da zamanlamalar kaybolmaz.
--
-- Takım ve ortam silinemez (uygulama 409 verir); ON DELETE CASCADE yalnızca proje silinirken iç silmelerin
-- sırası garanti olmadığı için var (bkz. V6__scenario.sql).
CREATE TABLE run_schedule (
    id               BIGSERIAL PRIMARY KEY,
    project_id       BIGINT        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    name             VARCHAR(200)  NOT NULL,
    suite_id         BIGINT        NOT NULL REFERENCES test_suite (id) ON DELETE CASCADE,
    environment_id   BIGINT        NOT NULL REFERENCES environment (id) ON DELETE CASCADE,
    -- Spring cron biçimi, 6 alan: saniye dakika saat gün ay haftanın-günü (ör. "0 0 2 * * *").
    cron             VARCHAR(100)  NOT NULL,
    -- Cron'un hangi saat dilimine göre okunacağı (ör. "Europe/Istanbul"). Sunucunun saat dilimine güvenmiyoruz.
    time_zone        VARCHAR(50)   NOT NULL,
    -- Her çalıştırmada takıma verilecek girdi değişkenleri. Sentetik test verisi; sır KONMAZ.
    variables        JSONB         NOT NULL DEFAULT '{}',
    enabled          BOOLEAN       NOT NULL DEFAULT TRUE,
    -- Bir sonraki çalışma anı; kapalı zamanlamada NULL.
    next_run_at      TIMESTAMPTZ,
    last_run_at      TIMESTAMPTZ,
    -- Son çalıştırmanın geçmiş kaydı. Yabancı anahtar YOK: saklama süresi dolunca kayıt silinebilir.
    last_run_id      BIGINT,
    last_status      VARCHAR(20),
    -- Takım hiç çalışamadıysa nedeni (ör. sınır dolu); maskelenmiş ve kısa.
    last_message     VARCHAR(500),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (project_id, name),
    CHECK (last_status IN ('PASSED', 'FAILED', 'ERROR')),
    CHECK (enabled = (next_run_at IS NOT NULL))
);

-- Zamanlayıcının her turdaki sorgusu: "açık ve zamanı gelmiş olanlar". Kısmi indeks yalnızca açık satırları tutar.
CREATE INDEX run_schedule_due_idx ON run_schedule (next_run_at) WHERE enabled;
CREATE INDEX run_schedule_suite_idx ON run_schedule (suite_id);
CREATE INDEX run_schedule_environment_idx ON run_schedule (environment_id);

-- Geçmişte çalıştırmayı kimin başlattığı: bir kullanıcı (MANUAL) ya da zamanlayıcı (SCHEDULE).
-- Eski kayıtların hepsi elle çalıştırılmıştı, varsayılan bu yüzden MANUAL.
ALTER TABLE run_record
    ADD COLUMN triggered_by VARCHAR(20) NOT NULL DEFAULT 'MANUAL'
        CHECK (triggered_by IN ('MANUAL', 'SCHEDULE'));
