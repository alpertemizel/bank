import { useState, type FormEvent } from 'react'
import { setupFirstAdmin, type Session } from '../api/auth'
import { errorMessage } from '../api/client'
import NewPasswordFields from './NewPasswordFields'

// İlk açılış: veritabanında hiç kullanıcı yok. Oluşturulan kişi sistem yöneticisi olur; diğer kullanıcıları o ekler.
export default function SetupForm({ onDone }: { onDone: (session: Session) => void }) {
  const [username, setUsername] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [password, setPassword] = useState('')
  const [repeat, setRepeat] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      onDone(await setupFirstAdmin(username, displayName, password))
    } catch (e) {
      setError(errorMessage(e))
      setBusy(false)
    }
  }

  return (
    <div className="card border-0">
      <form onSubmit={handleSubmit} className="card-body flex flex-col gap-4 p-6">
        <div>
          <h1 className="mb-1 text-xl font-bold">İlk yöneticiyi oluşturun</h1>
          <p className="mb-0 text-sm text-muted">
            Henüz kullanıcı yok. Bu hesap sistem yöneticisi olur: diğer kullanıcıları ve API'leri o ekler.
          </p>
        </div>
        {error && <div className="alert alert-subtle-danger" role="alert">{error}</div>}
        <div className="form-field">
          <label htmlFor="displayName" className="form-label">Ad soyad</label>
          <input id="displayName" className="form-control" autoComplete="name" autoFocus required maxLength={100}
            value={displayName} onChange={(e) => setDisplayName(e.target.value)} />
        </div>
        <div className="form-field">
          <label htmlFor="username" className="form-label">Kullanıcı adı</label>
          <input id="username" className="form-control" autoComplete="username" autoCapitalize="none" required
            maxLength={50} value={username} onChange={(e) => setUsername(e.target.value)} />
        </div>
        <NewPasswordFields password={password} repeat={repeat} onPasswordChange={setPassword} onRepeatChange={setRepeat} />
        <button type="submit" className="btn btn-primary" disabled={busy}>{busy ? 'Oluşturuluyor…' : 'Oluştur ve giriş yap'}</button>
      </form>
    </div>
  )
}
