-- Senaryonun varsayılan başlangıç değişkenleri (ör. {"musteriNo": "1000123"}). Çalıştırırken girilen değerler
-- bunların üzerine yazar; girilmeyenler için bu değerler kullanılır. Böylece aynı değer her seferinde elle
-- yazılmaz ve unutulduğu için senaryo "Tanımsız değişken" hatasıyla kalmaz.
--
-- Düz metin saklanır (run_schedule.variables gibi): sentetik test verisi içindir, sır KONMAZ.
-- Uygulama adı token/şifre gibi olan değişkenleri burada kabul etmez.
ALTER TABLE scenario
    ADD COLUMN default_variables JSONB NOT NULL DEFAULT '{}';
