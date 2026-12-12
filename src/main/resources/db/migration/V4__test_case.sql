-- Test case: kaydedilmiş, tekrar tekrar çalıştırılabilen bir API isteği.
--
-- Ortama bağlı DEĞİL: aynı test DEV, TEST ve UAT'ta çalıştırılabilsin diye ortam çalıştırma anında seçilir.
-- Kimlik bilgisi de burada değil, ortamda (şifreli) durur; Authorization/Cookie başlıkları kaydedilemez.
--
-- api_endpoint_id: testin hangi endpoint'i sınadığı (isteğe bağlı). Spec silinirse test kalır,
--                  yalnızca bağlantı kopar (ON DELETE SET NULL).
-- path_params:     {"paymentId": "PAY-001"}                 (JSON nesnesi)
-- query_params:    [{"name": "expand", "value": "items"}]  (JSON dizisi; aynı ad birden fazla olabilir)
-- headers:         [{"name": "Accept", "value": "application/json"}]
--
-- JSONB: PostgreSQL'in JSON'u ayrıştırılmış ikili biçimde sakladığı sütun tipi. Bu üç alan test case ile
-- her zaman birlikte okunup yazıldığı için ayrı tablolara bölmüyoruz.
-- Doğrulamalar (assertion) sonraki migration'da eklenecek.

CREATE TABLE test_case (
    id              BIGSERIAL PRIMARY KEY,
    project_id      BIGINT        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    api_endpoint_id BIGINT        REFERENCES api_endpoint (id) ON DELETE SET NULL,
    name            VARCHAR(200)  NOT NULL,
    description     VARCHAR(2000),
    http_method     VARCHAR(10)   NOT NULL,
    path            VARCHAR(2000) NOT NULL,
    path_params     JSONB         NOT NULL DEFAULT '{}',
    query_params    JSONB         NOT NULL DEFAULT '[]',
    headers         JSONB         NOT NULL DEFAULT '[]',
    body            TEXT,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (project_id, name)
);

-- Endpoint silinirken PostgreSQL bu endpoint'e bağlı testleri bulup NULL'lamalı; index olmadan
-- tüm test_case tablosunu tarardı. (Yabancı anahtar sütunlarına PostgreSQL otomatik index açmaz.)
CREATE INDEX test_case_api_endpoint_idx ON test_case (api_endpoint_id);
