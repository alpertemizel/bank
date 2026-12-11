import { useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import {
  deleteCredential,
  saveCredential,
  type AuthType,
  type Environment,
} from '../api/environments'

// Ekranda gösterilecek tip adları ve kısa açıklamaları.
export const authTypeLabels: Record<AuthType, string> = {
  BEARER: 'Bearer token',
  BASIC: 'Basic (kullanıcı + şifre)',
  API_KEY: 'API anahtarı (başlık)',
}

type Props = {
  projectId: number
  environment: Environment
  // Kaydetme / kaldırma bitince üst bileşen listeyi yenilesin diye.
  onChanged: () => Promise<void>
  onClose: () => void
}

// Bir ortamın kimlik bilgisini düzenleyen form.
//
// Sır (token/şifre) backend'den hiç gelmez; bu yüzden "secret" alanı her zaman boş başlar.
// Aynı tipte kayıtlı bir sır varken alan boş bırakılırsa backend eskisini korur.
export default function CredentialForm({ projectId, environment, onChanged, onClose }: Props) {
  const existing = environment.credential

  // ?? ("nullish coalescing"): soldaki null/undefined ise sağdakini kullan.
  const [authType, setAuthType] = useState<AuthType>(existing?.authType ?? 'BEARER')
  const [username, setUsername] = useState(existing?.username ?? '')
  const [headerName, setHeaderName] = useState(existing?.headerName ?? 'X-API-Key')
  const [secret, setSecret] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  // Kayıtlı sır yalnızca tip aynı kalırsa korunabilir; aksi halde yeni sır zorunlu.
  const canKeepSecret = existing !== null && existing.authType === authType

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      await saveCredential(projectId, environment.id, {
        authType,
        username: authType === 'BASIC' ? username : undefined,
        headerName: authType === 'API_KEY' ? headerName : undefined,
        secret,
      })
      setSecret('')
      await onChanged()
      onClose()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  async function handleRemove() {
    if (!confirm(`"${environment.name}" ortamının kimlik bilgisi kaldırılsın mı?`)) {
      return
    }
    try {
      await deleteCredential(projectId, environment.id)
      await onChanged()
      onClose()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="mt-6 rounded-lg border border-(--border-color-default) p-5">
      <h3 className="mb-1 text-base font-semibold">{environment.name} · Kimlik bilgisi</h3>
      <p className="mb-4 text-sm text-muted">
        Değerler şifreli saklanır ve bir daha gösterilmez; yalnızca maskeli hali görünür.
      </p>

      {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

      <form onSubmit={handleSubmit} className="flex flex-wrap items-end gap-4">
        <div className="form-field w-full sm:w-56">
          <label htmlFor="authType" className="form-label">Tip</label>
          <select
            id="authType"
            className="form-select"
            value={authType}
            // e.target.value tipi string; "as AuthType" ile TypeScript'e bu üç değerden biri olduğunu söylüyoruz.
            onChange={(e) => setAuthType(e.target.value as AuthType)}
          >
            {/* Object.entries: { BEARER: '...', ... } nesnesini [['BEARER', '...'], ...] dizisine çevirir. */}
            {Object.entries(authTypeLabels).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </select>
        </div>

        {authType === 'BASIC' && (
          <div className="form-field w-full sm:w-56">
            <label htmlFor="authUsername" className="form-label">Kullanıcı adı</label>
            <input
              id="authUsername"
              className="form-control"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              maxLength={200}
              autoComplete="off"
              required
            />
          </div>
        )}

        {authType === 'API_KEY' && (
          <div className="form-field w-full sm:w-56">
            <label htmlFor="authHeaderName" className="form-label">Başlık adı</label>
            <input
              id="authHeaderName"
              className="form-control"
              value={headerName}
              onChange={(e) => setHeaderName(e.target.value)}
              maxLength={100}
              pattern="[A-Za-z0-9\-]+"
              title="Yalnızca harf, rakam ve '-'"
              required
            />
          </div>
        )}

        <div className="form-field w-full sm:w-80">
          <label htmlFor="authSecret" className="form-label">
            {authType === 'BASIC' ? 'Şifre' : authType === 'BEARER' ? 'Token' : 'Anahtar'}
          </label>
          <input
            id="authSecret"
            // type="password": yazılanı noktalarla gizler.
            type="password"
            className="form-control"
            value={secret}
            onChange={(e) => setSecret(e.target.value)}
            maxLength={4000}
            // "new-password": tarayıcı kayıtlı şifrelerini buraya otomatik doldurmasın.
            autoComplete="new-password"
            placeholder={canKeepSecret ? `Kayıtlı: ${existing.maskedSecret} (boş = değişmez)` : ''}
            required={!canKeepSecret}
          />
        </div>

        <button type="submit" className="btn btn-primary" disabled={saving}>
          {saving ? 'Kaydediliyor…' : 'Kaydet'}
        </button>
        <button type="button" className="btn btn-outline-neutral" onClick={onClose}>Vazgeç</button>
        {existing && (
          <button type="button" className="btn btn-text-danger" onClick={handleRemove}>Kaldır</button>
        )}
      </form>
    </div>
  )
}
