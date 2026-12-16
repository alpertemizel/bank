import { Plus, X } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import { saveVariables, type Environment } from '../api/environments'
import { isSecretName, NAME_PATTERN } from './runVariables'

type Props = {
  projectId: number
  environment: Environment
  onChanged: () => Promise<void>
  onClose: () => void
}

// Formdaki bir satır. stored: kayıtlı bir GİZLİ değişken; değer kutusu boş kalırsa kayıtlı değer korunur
// (ekran gizli değeri hiç bilmez, backend göndermez).
type Row = { name: string; value: string; secret: boolean; stored: boolean }

// Bir ortamın değişkenleri: testlerde {{env.ad}} ile kullanılır. Aynı test DEV'de bir değerle, TEST'te başka bir
// değerle çalışır (ör. para birimi, müşteri numarası, limit). Gizli işaretlenenler şifreli saklanır,
// {{secret.ad}} ile kullanılır ve sonuçlarda "****" görünür (test kullanıcısının şifresi gibi).
export default function EnvironmentVariablesForm({ projectId, environment, onChanged, onClose }: Props) {
  const [rows, setRows] = useState<Row[]>(() =>
    environment.variables.map((v) => ({ name: v.name, value: v.value ?? '', secret: v.secret, stored: v.secret })),
  )
  const [error, setError] = useState<string | null>(null)
  const [saved, setSaved] = useState(false)
  const [saving, setSaving] = useState(false)

  function update(index: number, change: Partial<Row>) {
    setSaved(false)
    setRows(
      rows.map((row, i) => {
        if (i !== index) return row
        const next = { ...row, ...change }
        // Adı sır gibi olan değişken gizli olmak zorunda (backend de reddeder): kutuyu kendimiz işaretliyoruz.
        if (isSecretName(next.name)) next.secret = true
        // Gizlilik kaldırılınca kayıtlı gizli değer düz değere dönüşmez: yeni değer girilmeli.
        if (!next.secret) next.stored = false
        return next
      }),
    )
  }

  // Satır başına sorun; Kaydet'i bunlar varken kapatıyoruz. Backend aynı kuralları denetler.
  const names = rows.map((r) => r.name.trim().toLowerCase())
  const problems = rows.map((row, i) => {
    const name = row.name.trim()
    if (name === '') return 'Ad girin.'
    if (!NAME_PATTERN.test(name)) return 'Harf ya da _ ile başlamalı; yalnızca İngilizce harf, rakam ve _.'
    if (names.indexOf(name.toLowerCase()) !== i) return 'Bu ad yukarıda da var.'
    if (row.secret && !row.stored && row.value === '') return 'Gizli değişkenin değerini girin.'
    return null
  })
  const invalid = problems.some((p) => p !== null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      // Gizli ve değeri boş: "kayıtlı değeri koru" demek.
      const updated = await saveVariables(
        projectId,
        environment.id,
        rows.map((r) => ({ name: r.name.trim(), value: r.value, secret: r.secret })),
      )
      // Kaydedilen yeni gizli değerler artık "kayıtlı": kutuları boşaltıyoruz, değer bir daha gösterilmez.
      setRows(updated.variables.map((v) => ({ name: v.name, value: v.value ?? '', secret: v.secret, stored: v.secret })))
      setError(null)
      setSaved(true)
      await onChanged()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="mt-6 rounded-lg border border-(--border-color-default) p-5">
      <h3 className="mb-1 text-base font-semibold">{environment.name} · Değişkenler</h3>
      <p className="mb-4 text-sm text-muted">
        Testlerde <code>{'{{env.ad}}'}</code> ile kullanılır; her ortamda farklı değer olabilir. Gizli işaretlenenler
        şifreli saklanır, <code>{'{{secret.ad}}'}</code> ile kullanılır ve sonuçlarda maskelenir. Adı token, şifre gibi
        olan değişken gizli olmalı.
      </p>

      {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}
      {saved && <div className="alert alert-subtle-success mb-4" role="status">Değişkenler kaydedildi.</div>}

      <form onSubmit={handleSubmit}>
        {rows.length === 0 && <p className="mb-3 text-sm text-muted">Bu ortamın henüz değişkeni yok.</p>}
        <div className="flex flex-col gap-2">
          {rows.map((row, index) => (
            // Satırlar yalnızca sondan eklenip silindiği için sıra numarası key olabilir.
            <div key={index}>
              <div className="flex flex-wrap items-center gap-2">
                <input
                  className="form-control form-control-sm w-48 font-mono"
                  value={row.name}
                  onChange={(e) => update(index, { name: e.target.value })}
                  placeholder="currency"
                  maxLength={64}
                  aria-label="Değişken adı"
                />
                <input
                  // Gizli değer ekranda noktalarla görünür; tarayıcı şifre olarak kaydetmeye kalkmasın diye autoComplete kapalı.
                  type={row.secret ? 'password' : 'text'}
                  className="form-control form-control-sm min-w-48 flex-1 font-mono"
                  value={row.value}
                  onChange={(e) => update(index, { value: e.target.value })}
                  placeholder={row.stored ? '•••• kayıtlı (değiştirmek için yazın)' : 'Değer'}
                  maxLength={10000}
                  autoComplete="off"
                  aria-label="Değişken değeri"
                />
                <label className="flex items-center gap-1 text-sm" title={isSecretName(row.name) ? 'Adı sır gibi: gizli olmalı' : undefined}>
                  <input
                    type="checkbox"
                    className="form-check-input"
                    checked={row.secret}
                    disabled={isSecretName(row.name)}
                    onChange={(e) => update(index, { secret: e.target.checked })}
                  />
                  Gizli
                </label>
                {NAME_PATTERN.test(row.name.trim()) && (
                  <code className="text-sm text-muted">{`{{${row.secret ? 'secret' : 'env'}.${row.name.trim()}}}`}</code>
                )}
                <button
                  type="button"
                  className="btn btn-text-danger btn-sm ms-auto"
                  onClick={() => {
                    setSaved(false)
                    setRows(rows.filter((_, i) => i !== index))
                  }}
                  aria-label="Değişkeni sil"
                >
                  <X size={16} />
                </button>
              </div>
              {problems[index] && <div className="mt-1 text-sm text-danger">{problems[index]}</div>}
            </div>
          ))}
        </div>
        <div className="mt-2 mb-4">
          <button
            type="button"
            className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
            onClick={() => setRows([...rows, { name: '', value: '', secret: false, stored: false }])}
          >
            <Plus size={16} /> Değişken ekle
          </button>
        </div>
        <div className="flex gap-2">
          <button type="submit" className="btn btn-primary" disabled={saving || invalid}>
            {saving ? 'Kaydediliyor…' : 'Değişkenleri kaydet'}
          </button>
          <button type="button" className="btn btn-outline-neutral" onClick={onClose}>Kapat</button>
        </div>
      </form>
    </div>
  )
}
