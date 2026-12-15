-- Senaryolar, test takımları ve zamanlamalar artık bir projeye ait DEĞİL.
--
-- Neden? Bankada bir iş akışı birden çok servisten geçer: kimlik servisinden token al → PayHub'da ödeme
-- oluştur → Titan'da bakiyeyi kontrol et. Her servis TestHub'da ayrı bir proje; bu yüzden bir senaryonun
-- adımları farklı projelerin testlerinden oluşabilmeli. Testler ve ortamlar yine projelerde durur.
--
-- Çalıştırırken her proje için ayrı bir ortam seçilir (Auth → DEV, PayHub → TEST). Zamanlama bu seçimi
-- run_schedule_environment tablosunda saklar.

-- ---------------------------------------------------------------------------------------------------------
-- 1. Senaryo ve takım: project_id kalkar, ad artık tüm sistemde tekil.
--    Farklı projelerde aynı adı taşıyan kayıtlar varsa (ör. iki projede de "Duman testi"), çakışmasın diye
--    adlarının sonuna proje adı eklenir: "Duman testi (PayHub)". left(...): 200 karakter sınırını aşmasın.
-- ---------------------------------------------------------------------------------------------------------
UPDATE scenario s
SET name = left(s.name, 200 - length(p.name) - 3) || ' (' || p.name || ')'
FROM project p
WHERE p.id = s.project_id
  AND s.name IN (SELECT name FROM scenario GROUP BY name HAVING count(*) > 1);

-- Sütun silinince onu içeren UNIQUE (project_id, name) kısıtı da kendiliğinden silinir.
ALTER TABLE scenario DROP COLUMN project_id;
ALTER TABLE scenario ADD CONSTRAINT scenario_name_key UNIQUE (name);

UPDATE test_suite s
SET name = left(s.name, 200 - length(p.name) - 3) || ' (' || p.name || ')'
FROM project p
WHERE p.id = s.project_id
  AND s.name IN (SELECT name FROM test_suite GROUP BY name HAVING count(*) > 1);

ALTER TABLE test_suite DROP COLUMN project_id;
ALTER TABLE test_suite ADD CONSTRAINT test_suite_name_key UNIQUE (name);

-- ---------------------------------------------------------------------------------------------------------
-- 2. Zamanlama: tek ortam yerine "proje → ortam" eşlemesi.
-- ---------------------------------------------------------------------------------------------------------
CREATE TABLE run_schedule_environment (
    schedule_id    BIGINT NOT NULL REFERENCES run_schedule (id) ON DELETE CASCADE,
    project_id     BIGINT NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    -- Ortam silinemez (uygulama 409 verir); CASCADE yalnızca proje silinirken iç silmelerin sırası
    -- garanti olmadığı için var (bkz. V6__scenario.sql).
    environment_id BIGINT NOT NULL REFERENCES environment (id) ON DELETE CASCADE,
    PRIMARY KEY (schedule_id, project_id)
);

CREATE INDEX run_schedule_environment_env_idx ON run_schedule_environment (environment_id);

-- Mevcut zamanlamaların tek ortamı, o ortamın projesi için eşleme olur.
INSERT INTO run_schedule_environment (schedule_id, project_id, environment_id)
SELECT rs.id, e.project_id, e.id
FROM run_schedule rs JOIN environment e ON e.id = rs.environment_id;

UPDATE run_schedule s
SET name = left(s.name, 200 - length(p.name) - 3) || ' (' || p.name || ')'
FROM project p
WHERE p.id = s.project_id
  AND s.name IN (SELECT name FROM run_schedule GROUP BY name HAVING count(*) > 1);

-- environment_id ile birlikte run_schedule_environment_idx indeksi de silinir.
ALTER TABLE run_schedule DROP COLUMN environment_id;
ALTER TABLE run_schedule DROP COLUMN project_id;
ALTER TABLE run_schedule ADD CONSTRAINT run_schedule_name_key UNIQUE (name);

-- ---------------------------------------------------------------------------------------------------------
-- 3. Çalıştırma geçmişi: bir çalıştırma birden çok projeye dokunabilir.
--    run_record.project_id artık yalnızca TEK TEST çalıştırmalarında dolu (proje silinince onlar da silinir).
--    Yeni senaryo/takım çalıştırmalarında NULL; ilgili projeler run_record_project'te.
--    Eski senaryo/takım kayıtları tek projeliydi, project_id'leri olduğu gibi kalır.
-- ---------------------------------------------------------------------------------------------------------
ALTER TABLE run_record ALTER COLUMN project_id DROP NOT NULL;

-- Birden çok ortam olunca özet yazılır: "Auth: DEV, PayHub: TEST". 50 karakter yetmez.
ALTER TABLE run_record ALTER COLUMN environment_name TYPE VARCHAR(500);

-- "Bu projeyle ilgili çalıştırmalar" sorusu için: her çalıştırmanın dokunduğu projeler.
-- Proje silinince yalnızca bağlantı satırı silinir; çok projeli çalıştırmanın kaydı kalır.
CREATE TABLE run_record_project (
    run_id     BIGINT NOT NULL REFERENCES run_record (id) ON DELETE CASCADE,
    project_id BIGINT NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    PRIMARY KEY (run_id, project_id)
);

CREATE INDEX run_record_project_project_idx ON run_record_project (project_id, run_id);

INSERT INTO run_record_project (run_id, project_id)
SELECT id, project_id FROM run_record WHERE project_id IS NOT NULL;
