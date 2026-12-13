-- Çalıştırma geçmişi: her test / senaryo / takım çalıştırmasının kalıcı kaydı.
-- "Dün akşam PayHub regresyonu geçmiş miydi?", "Bu test ne zamandan beri kalıyor?" sorularının cevabı.
--
-- Hedefe (test/senaryo/takım) yabancı anahtar YOK: target_id üç farklı tabloyu gösterebilir ve hedef
-- silinse bile geçmiş kaydı kalmalı (silinen bir testin eski sonuçları da bir kanıttır). Bu yüzden
-- hedefin ve ortamın adı çalıştırma anındaki haliyle kopyalanır (target_name, environment_name).
--
-- result: ekrana dönen sonucun tamamı, JSON olarak (istek/yanıt, doğrulamalar...). Kaydedilmeden önce
-- maskelenmiştir (token, şifre, kart numarası, CVV); veritabanında maskesiz değer durmaz.
CREATE TABLE run_record (
    id               BIGSERIAL PRIMARY KEY,
    project_id       BIGINT       NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    kind             VARCHAR(20)  NOT NULL,
    target_id        BIGINT       NOT NULL,
    target_name      VARCHAR(200) NOT NULL,
    -- Ortam silinince geçmiş kalsın, bağlantı kopsun (adı environment_name'de duruyor).
    environment_id   BIGINT       REFERENCES environment (id) ON DELETE SET NULL,
    environment_name VARCHAR(50)  NOT NULL,
    started_at       TIMESTAMPTZ  NOT NULL,
    duration_ms      BIGINT       NOT NULL,
    passed           BOOLEAN      NOT NULL,
    passed_count     INT          NOT NULL,
    total_count      INT          NOT NULL,
    result           JSONB        NOT NULL,
    CHECK (kind IN ('TEST', 'SCENARIO', 'SUITE'))
);

-- Liste ekranı: "bu projenin son çalıştırmaları" ve "bu testin son çalıştırmaları".
CREATE INDEX run_record_project_idx ON run_record (project_id, started_at DESC);
CREATE INDEX run_record_target_idx ON run_record (project_id, kind, target_id, started_at DESC);
CREATE INDEX run_record_environment_idx ON run_record (environment_id);
