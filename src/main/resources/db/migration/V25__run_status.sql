-- Arka planda çalıştırma ve iptal (Faz 6a).
--
-- Önce: çalıştırma HTTP isteğinin içinde baştan sona sürüyor, geçmiş kaydı en sonda bir kez yazılıyordu. Veri setli
-- uzun bir senaryo dakikalarca bir istek thread'ini tutuyor, tarayıcı kapanınca izlenemiyor, yarıda durdurulamıyordu.
--
-- Şimdi: kayıt çalıştırma BAŞLARKEN "RUNNING" durumuyla yazılır, bitince sonucu ve son durumu güncellenir. Ekran
-- kaydı birkaç saniyede bir okuyarak ilerlemeyi izler; "İptal" isteği çalıştırmayı bir sonraki adımda durdurur.
--
-- status:
--   RUNNING      sürüyor; sonucu (result) henüz yok
--   COMPLETED    bitti; geçip geçmediği "passed" sütununda. Bu dosyadan önceki tüm kayıtlar böyle sayılır.
--   CANCELLED    kullanıcı iptal etti; o ana kadar çalışanların sonucu result'ta
--   INTERRUPTED  yarıda kaldı: uygulama kapandı ya da beklenmeyen bir hata oldu; result olmayabilir
--
-- DEFAULT yalnızca mevcut satırları doldurmak için; hemen kaldırılır ki uygulama durumu her zaman açıkça yazsın.
ALTER TABLE run_record ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'COMPLETED';
ALTER TABLE run_record ALTER COLUMN status DROP DEFAULT;
ALTER TABLE run_record ADD CONSTRAINT run_record_status_check
    CHECK (status IN ('RUNNING', 'COMPLETED', 'CANCELLED', 'INTERRUPTED'));

-- Sonuç yalnızca süren ve yarıda kalan çalıştırmada boş olabilir.
ALTER TABLE run_record ALTER COLUMN result DROP NOT NULL;
ALTER TABLE run_record ADD CONSTRAINT run_record_result_check
    CHECK (result IS NOT NULL OR status IN ('RUNNING', 'INTERRUPTED'));

-- Kısmi (partial) dizin: yalnızca RUNNING satırlarını içerir, bu yüzden çok küçüktür. "Şu an süren çalıştırmalar"
-- listesi ve açılıştaki "yarıda kalanları işaretle" güncellemesi tüm geçmişi taramaz.
CREATE INDEX run_record_running_idx ON run_record (started_at) WHERE status = 'RUNNING';
