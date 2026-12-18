-- Kullanıcılar, API (project) bazlı roller ve CI erişim anahtarları.
-- RBAC (role-based access control): kimin ne yapabileceğini rolüne göre belirlemek.

CREATE TABLE app_user (
    id                   BIGSERIAL PRIMARY KEY,
    -- Giriş adı: hep küçük harf saklanır; "Ayse" ile "ayse" iki ayrı kullanıcı olamasın.
    username             VARCHAR(50)  NOT NULL UNIQUE CHECK (username = lower(username)),
    display_name         VARCHAR(100) NOT NULL,
    -- Şifrenin kendisi ASLA saklanmaz; geri çevrilemeyen özeti (bcrypt) saklanır: "{bcrypt}$2a$10$...".
    password_hash        VARCHAR(200) NOT NULL,
    -- Şifrenin son değiştiği an: daha önce açılmış oturumlar bununla geçersiz olur.
    password_changed_at  TIMESTAMPTZ  NOT NULL,
    -- Şifreyi başkası (yönetici) belirledi: kullanıcı kendi şifresini belirlemeden başka bir şey yapamaz.
    must_change_password BOOLEAN      NOT NULL DEFAULT FALSE,
    -- Sistem yöneticisi: kullanıcıları ve API'leri yönetir, tüm API'lerde yönetici sayılır.
    admin                BOOLEAN      NOT NULL DEFAULT FALSE,
    -- Kullanıcı silinmez, kapatılır: denetim kaydındaki ad sonradan başka birine verilmesin.
    enabled              BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Kim, hangi API'de, hangi rolde? Satır yoksa kullanıcı o API'yi hiç görmez.
CREATE TABLE project_member (
    project_id BIGINT      NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    role       VARCHAR(20) NOT NULL CHECK (role IN ('VIEWER', 'EDITOR', 'ADMIN')),
    PRIMARY KEY (project_id, user_id)
);

-- Her istekte "bu kullanıcının rolleri" sorulur; birincil anahtar project_id ile başladığı için ayrı dizin.
CREATE INDEX project_member_user_idx ON project_member (user_id);

-- CI erişim anahtarı (API token): şifre yerine kullanılan uzun rastgele metin. Sahibinin yetkisiyle çalışır ama yalnızca
-- görebilir ve çalıştırabilir. Yalnızca oluşturulduğu an gösterilir; burada SHA-256 özeti durur.
CREATE TABLE api_token (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    name         VARCHAR(40)  NOT NULL,
    token_hash   VARCHAR(64)  NOT NULL UNIQUE,
    -- Anahtarın son 4 karakteri: listede hangisi olduğunu tanımak için.
    hint         VARCHAR(4)   NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at   TIMESTAMPTZ  NOT NULL,
    last_used_at TIMESTAMPTZ,
    UNIQUE (user_id, name)
);
