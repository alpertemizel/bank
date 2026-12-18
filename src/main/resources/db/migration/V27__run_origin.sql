-- Faz 6b: CI'dan çalıştırma ve yeniden çalıştırma.
--
-- triggered_by'a CI eklendi: GitLab gibi bir sürekli entegrasyon işinin başlattığı çalıştırma geçmişte ayrı görünür.
-- CHECK kısıtı yerinde değiştirilemez; eskisi silinip yenisi eklenir (adını V13'te PostgreSQL vermişti).
ALTER TABLE run_record DROP CONSTRAINT run_record_triggered_by_check;
ALTER TABLE run_record ADD CONSTRAINT run_record_triggered_by_check
    CHECK (triggered_by IN ('MANUAL', 'SCHEDULE', 'CI'));

-- rerun_of: bu çalıştırma hangi çalıştırmanın tekrarı. Asıl kayıt saklama süresi dolunca silinirse NULL olur; tekrarın
-- kendi sonucu kalır.
--
-- partial: test setinin yalnızca bir kısmı (kalanlar) çalıştı. "2/2 geçti" bütün setin geçtiği anlamına gelmez; bu
-- yüzden dashboard'da setin son durumu sayılmaz.
ALTER TABLE run_record
    ADD COLUMN rerun_of BIGINT REFERENCES run_record (id) ON DELETE SET NULL,
    ADD COLUMN partial  BOOLEAN NOT NULL DEFAULT FALSE;

-- Bir kayıt silinirken PostgreSQL onu gösteren tekrarları arar; dizin olmasa gece temizliğinde her silinen satır için
-- tüm tablo taranırdı. Kısmi dizin: çalıştırmaların çoğu tekrar değil, onlar dizinde yer kaplamaz.
CREATE INDEX run_record_rerun_of_idx ON run_record (rerun_of) WHERE rerun_of IS NOT NULL;
