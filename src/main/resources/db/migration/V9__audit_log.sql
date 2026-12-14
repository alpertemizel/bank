-- Denetim kaydı (audit log): "kim, ne zaman, neyi yaptı?"
-- Şartname: "Complete audit trail of test executions and configuration changes."
--
-- Her yapılandırma değişikliği (proje/ortam/kimlik bilgisi/API tanımı/test/senaryo/takım ekle-güncelle-sil),
-- her çalıştırma (test/senaryo/takım) ve her API Explorer isteği bir satır olarak yazılır.
--
-- Bilerek HİÇBİR yabancı anahtar yok: proje silinince ON DELETE CASCADE kayıtları da silerdi. Oysa
-- "projeyi kim, ne zaman sildi?" sorusunun cevabı tam da silinmiş bir proje için lazım. Bu yüzden
-- project_id yalnızca bir sayı, hedefin adı da o anki haliyle kopyalanır (target_name).
CREATE TABLE audit_event (
    id          BIGSERIAL PRIMARY KEY,
    occurred_at TIMESTAMPTZ   NOT NULL,
    -- İşlemi yapan kullanıcı. Kullanıcı girişi (6. hafta) gelene kadar "anonim".
    actor       VARCHAR(100)  NOT NULL,
    -- Proje dışı işlemlerde null olabilir (şimdilik hepsi bir projeye bağlı).
    project_id  BIGINT,
    action      VARCHAR(30)   NOT NULL,
    target_type VARCHAR(30)   NOT NULL,
    target_id   BIGINT,
    target_name VARCHAR(200),
    -- Kısa, insan okuyabilir açıklama: "Adres: http://a → http://b", "Ortam: DEV · GEÇTİ (3/3)".
    -- Sır (token/şifre) ASLA yazılmaz; kart verisi maskelenir.
    details     VARCHAR(1000)
);

CREATE INDEX audit_event_occurred_idx ON audit_event (occurred_at DESC, id DESC);
CREATE INDEX audit_event_project_idx ON audit_event (project_id, occurred_at DESC, id DESC);

-- Denetim kaydı yalnızca EKLENEBİLİR (append-only). Uygulamada bir hata olsa ya da biri veritabanına
-- doğrudan bağlansa bile UPDATE/DELETE reddedilir; geçmiş sessizce değiştirilemez.
--
-- Trigger (tetikleyici): tabloda bir olay olduğunda PostgreSQL'in kendiliğinden çalıştırdığı fonksiyon.
-- BEFORE UPDATE OR DELETE: değişiklik yapılmadan ÖNCE çalışır; RAISE EXCEPTION işlemi iptal eder.
-- $$ ... $$: fonksiyon gövdesini tırnak kaçışıyla uğraşmadan yazmak için PostgreSQL'in metin sınırlayıcısı.
CREATE FUNCTION audit_event_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_event kayıtları değiştirilemez ve silinemez';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_event_no_change
    BEFORE UPDATE OR DELETE ON audit_event
    FOR EACH ROW EXECUTE FUNCTION audit_event_append_only();
