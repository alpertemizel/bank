-- Faz 4a: tekrar deneme (retry).
--
-- retry_attempts: istek geçici bir hatayla sonuçlanırsa (bağlantı hatası, zaman aşımı, 429, 502, 503, 504) en fazla
-- kaç kez YENİDEN gönderilir. 0 = tekrar denenmez (varsayılan; mevcut testlerin davranışı değişmez).
--
-- Yalnızca güvenli (veriyi değiştirmeyen) metodlarda açılabilir: GET, HEAD, OPTIONS. Bir ödeme POST'u zaman aşımına
-- uğradığında banka işlemi yapmış olabilir; isteği yeniden göndermek çift ödeme demektir. Kuralı uygulama da denetler
-- (anlaşılır hata mesajı için); buradaki CHECK, kuralı atlayan bir yazımı veritabanı seviyesinde de durdurur.

ALTER TABLE test_case
    ADD COLUMN retry_attempts INTEGER NOT NULL DEFAULT 0;

ALTER TABLE test_case
    ADD CONSTRAINT test_case_retry_check CHECK (
        retry_attempts BETWEEN 0 AND 3
        AND (retry_attempts = 0 OR http_method IN ('GET', 'HEAD', 'OPTIONS'))
    );
