-- Takımın varsayılan başlangıç değişkenleri (V15'teki senaryo varsayılanlarının takım karşılığı).
-- Takımdaki her test bu değerlerle başlar; elle çalıştırırken ya da zamanlamada girilen değer bunların
-- üzerine yazar.
--
-- Düz metin saklanır: sentetik test verisi içindir, sır KONMAZ (uygulama adı token/şifre gibi olanları reddeder).
ALTER TABLE test_suite
    ADD COLUMN default_variables JSONB NOT NULL DEFAULT '{}';
