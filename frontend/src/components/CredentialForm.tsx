import { useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import {
  deleteCredential,
  saveCredential,
  testToken,
  type AuthType,
  type Environment,
  type TokenTestResult,
} from '../api/environments'

// Ekranda gösterilecek tip adları ve kısa açıklamaları.
export const authTypeLabels: Record<AuthType, string> = {
  BEARER: 'Bearer token',
  BASIC: 'Basic (kullanıcı + şifre)',
  API_KEY: 'API anahtarı (başlık)',
  OAUTH2_CLIENT_CREDENTIALS: 'OAuth2 client credentials',
}

// Sır alanının etiketi tipe göre değişir.
const secretLabels: Record<AuthType, string> = {
  BEARER: 'Token',
  BASIC: 'Şifre',
  API_KEY: 'Anahtar',
  OAUTH2_CLIENT_CREDENTIALS: 'Client secret',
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
// Sır (token/şifre/client secret) backend'den hiç gelmez; bu yüzden "secret" alanı her zaman boş başlar.
// Aynı tipte kayıtlı bir sır varken alan boş bırakılırsa backend eskisini korur.
export default function CredentialForm({ projectId, environment, onChanged, onClose }: Props) {
  const existing = environment.credential

  // ?? ("nullish coalescing"): soldaki null/undefined ise sağdakini kullan.
  const [authType, setAuthType] = useState<AuthType>(existing?.authType ?? 'BEARER')
  const [username, setUsername] = useState(existing?.username ?? '')
  const [headerName, setHeaderName] = useState(existing?.headerName ?? 'X-API-Key')
  const [tokenUrl, setTokenUrl] = useState(existing?.tokenUrl ?? '')
  const [scope, setScope] = useState(existing?.scope ?? '')
  const [secret, setSecret] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [testing, setTesting] = useState(false)
  const [testResult, setTestResult] = useState<TokenTestResult | null>(null)

  const isOAuth2 = authType === 'OAUTH2_CLIENT_CREDENTIALS'
  // Kayıtlı sır yalnızca tip aynı kalırsa korunabilir; aksi halde yeni sır zorunlu.
  const canKeepSecret = existing !== null && existing.authType === authType
  // "Token al" kayıtlı ayarlarla çalışır; bu yüzden yalnızca kayıtlı kimlik bilgisi OAuth2 ise gösterilir.
  const canTestToken = existing?.authType === 'OAUTH2_CLIENT_CREDENTIALS'

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      await saveCredential(projectId, environment.id, {
        authType,
        // BASIC'te kullanıcı adı, OAuth2'de client id aynı alana (username) gider.
        username: authType === 'BASIC' || isOAuth2 ? username : undefined,
        headerName: authType === 'API_KEY' ? headerName : undefined,
        tokenUrl: isOAuth2 ? tokenUrl : undefined,
        scope: isOAuth2 ? scope : undefined,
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

  async function handleTestToken() {
    setTesting(true)
    setError(null)
    setTestResult(null)
    try {
      setTestResult(await testToken(projectId, environment.id))
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setTesting(false)
    }
  }

  return (
    <div className="mt-6 rounded-lg border border-(--border-color-default) p-5">
      <h3 className="mb-1 text-base font-semibold">{environment.name} · Kimlik bilgisi</h3>
      <p className="mb-4 text-sm text-muted">
        Değerler şifreli saklanır ve bir daha gösterilmez; yalnızca maskeli hali görünür.
        {isOAuth2 && ' TestHub, istekten önce token adresinden access token alır ve süresi dolana kadar yeniden kullanır.'}
      </p>

      {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}
      {testResult && (
        <div className="alert alert-subtle-success mb-4" role="status">
          Token alındı: <code>{testResult.maskedToken}</code>
          {testResult.expiresIn !== null && ` · ${testResult.expiresIn} sn geçerli`}
          {testResult.scope && ` · scope: ${testResult.scope}`}
        </div>
      )}

      <form onSubmit={handleSubmit} className="flex flex-wrap items-end gap-4">
        <div className="form-field w-full sm:w-56">
          <label htmlFor="authType" className="form-label">Tip</label>
          <select
            id="authType"
            className="form-select"
            value={authType}
            // e.target.value tipi string; "as AuthType" ile TypeScript'e bu değerlerden biri olduğunu söylüyoruz.
            onChange={(e) => setAuthType(e.target.value as AuthType)}
          >
            {/* Object.entries: { BEARER: '...', ... } nesnesini [['BEARER', '...'], ...] dizisine çevirir. */}
            {Object.entries(authTypeLabels).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </select>
        </div>

        {isOAuth2 && (
          <div className="form-field w-full sm:w-96">
            <label htmlFor="authTokenUrl" className="form-label">Token adresi</label>
            <input
              id="authTokenUrl"
              type="url"
              className="form-control"
              value={tokenUrl}
              onChange={(e) => setTokenUrl(e.target.value)}
              maxLength={500}
              placeholder="https://sso-dev.demir.local/oauth2/token"
              required
            />
          </div>
        )}

        {(authType === 'BASIC' || isOAuth2) && (
          <div className="form-field w-full sm:w-56">
            <label htmlFor="authUsername" className="form-label">{isOAuth2 ? 'Client ID' : 'Kullanıcı adı'}</label>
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
          <label htmlFor="authSecret" className="form-label">{secretLabels[authType]}</label>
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

        {isOAuth2 && (
          <div className="form-field w-full sm:w-72">
            <label htmlFor="authScope" className="form-label">Scope (isteğe bağlı)</label>
            <input
              id="authScope"
              className="form-control"
              value={scope}
              onChange={(e) => setScope(e.target.value)}
              maxLength={500}
              placeholder="payments.read payments.write"
            />
          </div>
        )}

        <button type="submit" className="btn btn-primary" disabled={saving}>
          {saving ? 'Kaydediliyor…' : 'Kaydet'}
        </button>
        <button type="button" className="btn btn-outline-neutral" onClick={onClose}>Vazgeç</button>
        {canTestToken && (
          <button
            type="button"
            className="btn btn-outline-neutral"
            onClick={handleTestToken}
            disabled={testing}
            title="Kayıtlı ayarlarla token sunucusundan token almayı dener"
          >
            {testing ? 'Token alınıyor…' : 'Token al (dene)'}
          </button>
        )}
        {existing && (
          <button type="button" className="btn btn-text-danger" onClick={handleRemove}>Kaldır</button>
        )}
      </form>
    </div>
  )
}
