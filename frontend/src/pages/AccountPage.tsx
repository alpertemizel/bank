import { Copy } from 'lucide-react'
import { useEffect, useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import { createToken, deleteToken, listTokens, type ApiToken } from '../api/users'
import ChangePasswordForm from '../session/ChangePasswordForm'
import { useSession } from '../session/useSession'

// "/account": kullanıcının kendi şifresi ve CI erişim anahtarları.
export default function AccountPage() {
  const { user, setSession } = useSession()
  return (
    <>
      <h1 className="mb-2 text-2xl font-bold">Hesabım</h1>
      <p className="mb-6 text-muted">{user.displayName} · {user.username}{user.admin && ' · sistem yöneticisi'}</p>
      <div className="card mb-6 border-0">
        <div className="card-body max-w-md p-5">
          <h2 className="card-title mb-4 text-lg">Şifre</h2>
          <ChangePasswordForm username={user.username} onDone={setSession} />
        </div>
      </div>
      <TokensCard />
    </>
  )
}

function TokensCard() {
  const [tokens, setTokens] = useState<ApiToken[] | null>(null)
  const [name, setName] = useState('')
  const [days, setDays] = useState(90)
  const [created, setCreated] = useState<ApiToken | null>(null)
  const [copied, setCopied] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    listTokens().then(setTokens).catch((e) => setError(errorMessage(e)))
  }, [])

  async function handleCreate(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      setCreated(await createToken(name, days))
      setCopied(false)
      setName('')
      setTokens(await listTokens())
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  async function handleDelete(token: ApiToken) {
    if (!confirm(`"${token.name}" anahtarı silinsin mi? Onu kullanan CI işleri hemen çalışmaz olur.`)) return
    try {
      await deleteToken(token.id)
      if (created?.id === token.id) setCreated(null)
      setTokens(await listTokens())
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="card border-0">
      <div className="card-body p-5">
        <h2 className="card-title mb-1 text-lg">CI erişim anahtarları</h2>
        <p className="text-sm text-muted">
          CI betiği şifrenizle değil bir anahtarla çalışır. Anahtar sizin görebildiğiniz API'leri görür ve testleri
          çalıştırır; hiçbir şeyi değiştiremez. CI'da <code>TESTHUB_TOKEN</code> adlı gizli değişkene koyun.
        </p>

        {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

        {created?.token && (
          <div className="alert alert-subtle-success mb-4 block" role="status">
            <p className="mb-2 font-semibold">"{created.name}" hazır. Şimdi kopyalayın; bir daha gösterilmeyecek.</p>
            <div className="flex flex-wrap items-center gap-2">
              <code className="break-all">{created.token}</code>
              <button type="button" className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1"
                onClick={() => void navigator.clipboard.writeText(created.token!).then(() => setCopied(true))}>
                <Copy size={14} /> {copied ? 'Kopyalandı' : 'Kopyala'}
              </button>
            </div>
          </div>
        )}

        <form onSubmit={handleCreate} className="mb-6 flex flex-wrap items-end gap-4">
          <div className="form-field w-full sm:w-64">
            <label htmlFor="tokenName" className="form-label">Ad</label>
            <input id="tokenName" className="form-control" autoComplete="off" required maxLength={40} placeholder="gitlab-ci"
              value={name} onChange={(e) => setName(e.target.value)} />
          </div>
          <div className="form-field">
            <label htmlFor="tokenDays" className="form-label">Geçerlilik</label>
            <select id="tokenDays" className="form-select" value={days} onChange={(e) => setDays(Number(e.target.value))}>
              <option value={30}>30 gün</option>
              <option value={90}>90 gün</option>
              <option value={365}>1 yıl</option>
            </select>
          </div>
          <button type="submit" className="btn btn-primary" disabled={busy}>Anahtar oluştur</button>
        </form>

        {tokens === null ? (
          !error && <p className="mb-0 text-muted">Yükleniyor…</p>
        ) : tokens.length === 0 ? (
          <p className="mb-0 text-muted">Henüz anahtarınız yok.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="table whitespace-nowrap">
              <thead>
                <tr>
                  <th scope="col" className="ps-0">Ad</th>
                  <th scope="col">Anahtar</th>
                  <th scope="col">Bitiş</th>
                  <th scope="col">Son kullanım</th>
                  <th scope="col"></th>
                </tr>
              </thead>
              <tbody>
                {tokens.map((token) => (
                  <tr key={token.id}>
                    <td className="ps-0 font-semibold">{token.name}</td>
                    <td><code className="text-muted">…{token.hint}</code></td>
                    <td>
                      {new Date(token.expiresAt).toLocaleDateString('tr-TR')}
                      {new Date(token.expiresAt) < new Date() && <span className="badge badge-subtle-danger ms-2">süresi doldu</span>}
                    </td>
                    <td className="text-muted">{token.lastUsedAt ? new Date(token.lastUsedAt).toLocaleString('tr-TR') : 'Hiç'}</td>
                    <td className="pe-0 text-end">
                      <button className="btn btn-text-danger btn-sm" onClick={() => void handleDelete(token)}>Sil</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  )
}
