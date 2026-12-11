-- Ortam kimlik bilgileri: test edilen API'ye istek atarken kullanılacak token / şifre / API anahtarı.
-- Bir ortamın en fazla bir kimlik bilgisi olduğu için ayrı tablo yerine environment tablosuna sütun ekliyoruz.
--
-- auth_type             BEARER  → "Authorization: Bearer <secret>"
--                       BASIC   → "Authorization: Basic base64(<username>:<secret>)"
--                       API_KEY → "<auth_header_name>: <secret>"
-- auth_secret_encrypted Sır AES-GCM ile şifrelenmiş halde ("v1:..."). Düz metin hiçbir zaman saklanmaz.
-- auth_secret_masked    Ekranda gösterilecek maskeli hali ("****abcd" ya da "****"). Kayıt anında üretilir;
--                       böylece listelemek için her seferinde şifre çözmek gerekmez.

ALTER TABLE environment
    ADD COLUMN auth_type             VARCHAR(20),
    ADD COLUMN auth_username         VARCHAR(200),
    ADD COLUMN auth_header_name      VARCHAR(100),
    ADD COLUMN auth_secret_encrypted TEXT,
    ADD COLUMN auth_secret_masked    VARCHAR(20);

ALTER TABLE environment
    ADD CONSTRAINT environment_auth_type_check
        CHECK (auth_type IN ('BEARER', 'BASIC', 'API_KEY')),
    -- Ya hiç kimlik bilgisi yok (hepsi NULL) ya da tip + şifreli sır + maske birlikte var.
    ADD CONSTRAINT environment_auth_complete_check
        CHECK ((auth_type IS NULL AND auth_username IS NULL AND auth_header_name IS NULL
                    AND auth_secret_encrypted IS NULL AND auth_secret_masked IS NULL)
            OR (auth_type IS NOT NULL AND auth_secret_encrypted IS NOT NULL AND auth_secret_masked IS NOT NULL));
