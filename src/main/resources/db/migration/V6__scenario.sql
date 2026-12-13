-- Senaryo: birbirine bağımlı test case'lerin sıralı çalıştırılması (ör. ödeme yaşam döngüsü:
-- token al → hesapları getir → ödeme oluştur → onayla → durumu doğrula).
-- Bir adımda yanıttan çekilen değişken (accessToken, paymentId...) sonraki adımlarda {{ad}} ile kullanılır.
--
-- Senaryo da test case gibi ortama bağlı DEĞİL; ortam çalıştırırken seçilir.

CREATE TABLE scenario (
    id          BIGSERIAL PRIMARY KEY,
    project_id  BIGINT        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    name        VARCHAR(200)  NOT NULL,
    description VARCHAR(2000),
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (project_id, name)
);

-- Senaryonun adımları: hangi test, kaçıncı sırada. Aynı test birden fazla adımda olabilir
-- (ör. ödemeden önce ve sonra bakiye sorgula); bu yüzden anahtar (scenario_id, position).
--
-- Senaryoda kullanılan bir test silinemez (senaryo sessizce bozulmasın). Bu kuralı uygulama denetler
-- (TestCaseService.delete → 409). Veritabanında ise ON DELETE CASCADE var; neden?
-- Proje silinirken PostgreSQL hem testleri hem senaryoları CASCADE ile siler. Bu iç silmeler ayrı ayrı
-- çalışır ve sırası garanti değildir: test, adımından önce silinmeye çalışılırsa kısıtlayıcı bir yabancı
-- anahtar (NO ACTION / RESTRICT) projenin silinmesini engellerdi.
CREATE TABLE scenario_step (
    scenario_id  BIGINT NOT NULL REFERENCES scenario (id) ON DELETE CASCADE,
    position     INT    NOT NULL,
    test_case_id BIGINT NOT NULL REFERENCES test_case (id) ON DELETE CASCADE,
    PRIMARY KEY (scenario_id, position)
);

-- Test silinirken PostgreSQL "bu test bir adımda kullanılıyor mu?" diye bakar; index olmadan tabloyu tarar.
CREATE INDEX scenario_step_test_case_idx ON scenario_step (test_case_id);
