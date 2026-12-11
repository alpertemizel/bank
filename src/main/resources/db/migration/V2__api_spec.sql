-- OpenAPI import: yüklenen API tanım dosyaları ve içlerinden çıkarılan endpoint'ler.

-- Bir projeye yüklenmiş OpenAPI/Swagger dosyası (ör. "PayHub Payments API" v1.2).
-- content: dosyanın ham hali. Endpoint detayları (parametreler, body şeması) ileride
-- API Explorer'da gerektiğinde buradan tekrar okunacak.
CREATE TABLE api_spec (
    id          BIGSERIAL PRIMARY KEY,
    project_id  BIGINT       NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    title       VARCHAR(200) NOT NULL,          -- info.title
    version     VARCHAR(50),                    -- info.version
    file_name   VARCHAR(255),
    content     TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (project_id, title)
);

-- Spec'teki her (method, path) çifti bir endpoint'tir: ör. POST /payments.
CREATE TABLE api_endpoint (
    id           BIGSERIAL PRIMARY KEY,
    api_spec_id  BIGINT        NOT NULL REFERENCES api_spec (id) ON DELETE CASCADE,
    http_method  VARCHAR(10)   NOT NULL,        -- GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS, TRACE
    path         VARCHAR(500)  NOT NULL,        -- /payments/{paymentId}
    operation_id VARCHAR(200),
    summary      VARCHAR(500),
    tag          VARCHAR(100),                  -- spec'teki ilk tag; ekranda gruplamak için
    deprecated   BOOLEAN       NOT NULL DEFAULT FALSE,
    -- Bu UNIQUE kuralı arka planda (api_spec_id, http_method, path) üzerinde bir index de oluşturur;
    -- "WHERE api_spec_id = ?" sorguları bu index'in ilk sütununu kullanır, ayrı index gerekmez.
    UNIQUE (api_spec_id, http_method, path)
);
