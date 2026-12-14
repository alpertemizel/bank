-- Saklama süresi (retention) temizliği: "started_at'i şu tarihten eski TÜM kayıtları sil".
-- Mevcut indeksler (project_id, started_at) sırasında; sorgu proje vermediği için onları kullanamaz ve
-- tablonun tamamını tarar. Yalnızca started_at üzerindeki bu indeks eski satırları doğrudan bulur.
CREATE INDEX run_record_started_idx ON run_record (started_at);
