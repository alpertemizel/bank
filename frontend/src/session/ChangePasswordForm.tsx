import { useState, type FormEvent } from 'react'
import { changePassword, type Session } from '../api/auth'
import { errorMessage } from '../api/client'
import NewPasswordFields from './NewPasswordFields'

// Kendi şifresini değiştirme: hem ilk girişte zorunlu ekranda hem Hesabım sayfasında kullanılır.
export default function ChangePasswordForm({ username, onDone }: { username: string; onDone: (session: Session) => void }) {
  const [current, setCurrent] = useState('')
  const [password, setPassword] = useState('')
  const [repeat, setRepeat] = useState('')
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null)

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setMessage(null)
    try {
      const session = await changePassword(current, password)
      setCurrent('')
      setPassword('')
      setRepeat('')
      setMessage({ ok: true, text: 'Şifreniz değişti. Diğer cihazlardaki oturumlarınız kapatıldı.' })
      onDone(session)
    } catch (e) {
      setMessage({ ok: false, text: errorMessage(e) })
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={handleSubmit} className="flex flex-col gap-4">
      {message && (
        <div className={`alert ${message.ok ? 'alert-subtle-success' : 'alert-subtle-danger'}`} role="alert">{message.text}</div>
      )}
      {/* Görünmez alan: şifre yöneticisi yeni şifreyi hangi kullanıcı için kaydedeceğini bilsin. */}
      <input type="text" hidden readOnly autoComplete="username" value={username} />
      <div className="form-field">
        <label htmlFor="currentPassword" className="form-label">Şu anki şifre</label>
        <input id="currentPassword" type="password" className="form-control" autoComplete="current-password" required
          maxLength={200} value={current} onChange={(e) => setCurrent(e.target.value)} />
      </div>
      <NewPasswordFields password={password} repeat={repeat} onPasswordChange={setPassword} onRepeatChange={setRepeat} />
      <button type="submit" className="btn btn-primary self-start" disabled={busy}>{busy ? 'Kaydediliyor…' : 'Şifreyi değiştir'}</button>
    </form>
  )
}
