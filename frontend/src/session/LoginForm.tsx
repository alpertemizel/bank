import { useState, type FormEvent } from 'react'
import { login, type Session } from '../api/auth'
import { errorMessage } from '../api/client'

export default function LoginForm({ onDone }: { onDone: (session: Session) => void }) {
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      onDone(await login(username, password))
    } catch (e) {
      setError(errorMessage(e))
      setPassword('')
      setBusy(false)
    }
  }

  return (
    <div className="card border-0">
      <form onSubmit={handleSubmit} className="card-body flex flex-col gap-4 p-6">
        <h1 className="mb-0 text-xl font-bold">Giriş</h1>
        {error && <div className="alert alert-subtle-danger" role="alert">{error}</div>}
        <div className="form-field">
          <label htmlFor="username" className="form-label">Kullanıcı adı</label>
          {/* autoComplete: tarayıcının şifre yöneticisi hangi kutunun ne olduğunu bundan anlar. */}
          <input id="username" className="form-control" autoComplete="username" autoCapitalize="none" autoFocus required
            maxLength={100} value={username} onChange={(e) => setUsername(e.target.value)} />
        </div>
        <div className="form-field">
          <label htmlFor="password" className="form-label">Şifre</label>
          <input id="password" type="password" className="form-control" autoComplete="current-password" required
            maxLength={200} value={password} onChange={(e) => setPassword(e.target.value)} />
        </div>
        <button type="submit" className="btn btn-primary" disabled={busy}>{busy ? 'Giriş yapılıyor…' : 'Giriş yap'}</button>
        <p className="mb-0 text-sm text-muted">Şifrenizi unuttuysanız sistem yöneticinizden sıfırlamasını isteyin.</p>
      </form>
    </div>
  )
}
