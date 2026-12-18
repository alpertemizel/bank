-- Çalıştırma anlık görüntüsü (run snapshot), Faz 5a.
--
-- Sorun: geçmişte çalıştırmanın SONUCU duruyor ama neyle çalıştığı durmuyordu. Senaryo, test ya da veri seti
-- sonradan değişince "3 gün önceki çalıştırmada bu test hangi adrese gitti, hangi doğrulamaları vardı?" sorusunun
-- cevabı kayboluyordu.
--
-- Çözüm: çalıştırma başlarken motorun kullanacağı tanımların değişmez bir kopyası alınır ve burada saklanır:
-- senaryo/takım tanımı, testlerin tam hali, veri setinin satırları, seçilen ortamlar (adres, kimlik bilgisinin
-- maskeli özeti, kullanılan ortam değişkenleri) ve başlangıç değişkenleri. Sırların DEĞERİ hiçbir zaman yazılmaz;
-- yalnızca adları.
--
-- Neden run_record'da bir sütun değil de ayrı tablo? Geçmiş listesi her sayfada 20 satır okur; veri setli bir
-- senaryonun kopyası 1000 satırlık veriyi içerebilir. Ayrı tabloda kopya yalnızca istenince okunur.
--
-- Bire bir ilişki: run_id hem birincil anahtar hem run_record'a yabancı anahtar. ON DELETE CASCADE: saklama süresi
-- dolup (ya da proje silinip) çalıştırma kaydı silinince kopyası da silinir; sahipsiz kopya kalmaz.
--
-- Eski çalıştırmaların kopyası yok (bu tablo yeni); ekran bunu "anlık görüntüden önceki çalıştırma" diye gösterir.
CREATE TABLE run_snapshot (
    run_id  BIGINT PRIMARY KEY REFERENCES run_record (id) ON DELETE CASCADE,
    content JSONB  NOT NULL
);

-- Kopya DEĞİŞTİRİLEMEZ: UPDATE reddedilir (denetim kaydındaki tetikleyiciyle aynı yöntem, bkz. V9). Silmeye izin var;
-- yoksa saklama süresi temizliği ve proje silme çalışmazdı.
CREATE FUNCTION run_snapshot_immutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'run_snapshot kayıtları değiştirilemez';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER run_snapshot_no_update
    BEFORE UPDATE ON run_snapshot
    FOR EACH ROW EXECUTE FUNCTION run_snapshot_immutable();
