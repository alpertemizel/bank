-- Test takımı (suite): birbirinden BAĞIMSIZ testlerin toplu çalıştırılması (ör. "PayHub hesap uç noktaları").
-- Senaryodan farkı: testler arasında değişken aktarılmaz ve bir testin kalması diğerlerini durdurmaz.
-- Takım da ortama bağlı değil; ortam çalıştırırken seçilir.

CREATE TABLE test_suite (
    id          BIGSERIAL PRIMARY KEY,
    project_id  BIGINT        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    name        VARCHAR(200)  NOT NULL,
    description VARCHAR(2000),
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (project_id, name)
);

-- Takımdaki testler ve çalışma sırası. Bağımsız testleri aynı takımda iki kez çalıştırmanın anlamı yok;
-- UNIQUE (suite_id, test_case_id) bunu veritabanında da garanti eder (uygulama önce 400 ile reddeder).
-- DEFERRABLE INITIALLY DEFERRED: kural her UPDATE'te değil, işlem (transaction) sonunda denetlenir.
-- Sıra değişince Hibernate satırları tek tek günceller; iki testin yeri değişirken ara adımda aynı test
-- iki satırda görünür. Anlık denetim bu geçici durumu hata sayardı.
--
-- ON DELETE CASCADE'in nedeni senaryodakiyle aynı (bkz. V6__scenario.sql): takımda kullanılan test
-- uygulamada silinemez (409), ama proje silinirken iç silmelerin sırası garanti olmadığından
-- kısıtlayıcı bir yabancı anahtar projenin silinmesini engellerdi.
CREATE TABLE test_suite_item (
    suite_id     BIGINT NOT NULL REFERENCES test_suite (id) ON DELETE CASCADE,
    position     INT    NOT NULL,
    test_case_id BIGINT NOT NULL REFERENCES test_case (id) ON DELETE CASCADE,
    PRIMARY KEY (suite_id, position),
    UNIQUE (suite_id, test_case_id) DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX test_suite_item_test_case_idx ON test_suite_item (test_case_id);
