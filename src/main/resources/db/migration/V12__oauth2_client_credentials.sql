-- OAuth2 "client credentials" kimlik bilgisi (şartname P0).
--
-- Akış: TestHub, ortamın token adresine client id + client secret ile POST atar, bir access token alır ve
-- test edilen API'ye "Authorization: Bearer <access token>" ile gider. Token süresi dolana kadar bellekte
-- saklanır (bkz. OAuth2TokenService); veritabanına YAZILMAZ.
--
-- Mevcut sütunlar yeniden kullanılır:
--   auth_username          → client id
--   auth_secret_encrypted  → client secret (şifreli)
--   auth_secret_masked     → client secret'ın maskeli hali
-- Yeni sütunlar:
--   auth_token_url         → token adresi (ör. https://sso-dev.demir.local/oauth2/token); allowlist'e tabi
--   auth_scope             → istenecek yetkiler, boşlukla ayrılmış (ör. "payments.read payments.write"); isteğe bağlı

ALTER TABLE environment
    -- "OAUTH2_CLIENT_CREDENTIALS" 25 karakter; V3'teki 20 yetmiyor.
    ALTER COLUMN auth_type TYPE VARCHAR(30),
    ADD COLUMN auth_token_url VARCHAR(500),
    ADD COLUMN auth_scope     VARCHAR(500);

-- CHECK kısıtını değiştirmenin yolu: eskisini kaldırıp yenisini eklemek (PostgreSQL'de "ALTER CONSTRAINT" yok).
ALTER TABLE environment
    DROP CONSTRAINT environment_auth_type_check,
    ADD CONSTRAINT environment_auth_type_check
        CHECK (auth_type IN ('BEARER', 'BASIC', 'API_KEY', 'OAUTH2_CLIENT_CREDENTIALS'));

ALTER TABLE environment
    DROP CONSTRAINT environment_auth_complete_check,
    ADD CONSTRAINT environment_auth_complete_check
        CHECK ((auth_type IS NULL AND auth_username IS NULL AND auth_header_name IS NULL
                    AND auth_secret_encrypted IS NULL AND auth_secret_masked IS NULL
                    AND auth_token_url IS NULL AND auth_scope IS NULL)
            OR (auth_type IS NOT NULL AND auth_secret_encrypted IS NOT NULL AND auth_secret_masked IS NOT NULL));

-- OAuth2'de token adresi ve client id zorunlu; diğer tiplerde token adresi/scope olamaz.
ALTER TABLE environment
    ADD CONSTRAINT environment_auth_oauth2_check
        CHECK ((auth_type = 'OAUTH2_CLIENT_CREDENTIALS' AND auth_token_url IS NOT NULL AND auth_username IS NOT NULL)
            OR (auth_type IS DISTINCT FROM 'OAUTH2_CLIENT_CREDENTIALS' AND auth_token_url IS NULL AND auth_scope IS NULL));
