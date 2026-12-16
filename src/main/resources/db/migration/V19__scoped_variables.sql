-- Faz 2: kapsamlı değişkenler. Üç ek:
--
-- 1) Ortam değişkenleri: {{env.currency}} ve {{secret.testPassword}}. Aynı test DEV'de ve TEST'te farklı değerlerle
--    çalışır; değer ortama göre buradan gelir. secret = true olanların değeri SecretCipher ile şifreli ("v1:...")
--    saklanır, API'de ve sonuçlarda hiç görünmez. Ortam silinince değişkenleri de silinir.
--    Ayrı tablo (JSONB değil): şifreli değerler satır satır durur, bir değişkeni sorgulamak/silmek kolay.
CREATE TABLE environment_variable (
    environment_id BIGINT      NOT NULL REFERENCES environment (id) ON DELETE CASCADE,
    name           VARCHAR(64) NOT NULL,
    secret         BOOLEAN     NOT NULL,
    value          TEXT        NOT NULL,
    PRIMARY KEY (environment_id, name)
);

-- 2) Senaryo adım anahtarı: {{steps.login.accessToken}} → "login" adımının çektiği accessToken.
--    Var olan adımlara "step1", "step2"... verilir; kullanıcı ekrandan anlamlı bir adla değiştirebilir.
ALTER TABLE scenario_step ADD COLUMN step_key VARCHAR(64);
UPDATE scenario_step SET step_key = 'step' || (position + 1);
ALTER TABLE scenario_step ALTER COLUMN step_key SET NOT NULL;
-- Bir senaryoda aynı anahtar iki kez olamaz. DEFERRABLE INITIALLY DEFERRED: kural transaction sonunda denetlenir.
-- Adımların sırası değişince Hibernate satırları tek tek günceller; arada iki satırın anahtarı bir anlığına
-- aynı olabilir (V7'deki test_suite_item ile aynı durum).
ALTER TABLE scenario_step
    ADD CONSTRAINT scenario_step_key_unique UNIQUE (scenario_id, step_key) DEFERRABLE INITIALLY DEFERRED;

-- 3) Veri seti sütun türleri: {"amount": "NUMBER", "active": "BOOLEAN"}. Yazılmayan sütun metindir (TEXT).
--    JSON gövdede "amount": "{{data.amount}}" yazılınca NUMBER sütunun değeri tırnaksız sayı olarak gider.
--    Değerlerin kendisi yine metin saklanır; tür yalnızca gönderirken (ve kaydederken denetimde) kullanılır.
ALTER TABLE dataset ADD COLUMN column_types JSONB NOT NULL DEFAULT '{}'::jsonb;
