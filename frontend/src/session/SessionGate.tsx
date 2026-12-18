import { useEffect, useState, type ReactNode } from 'react'
import { getSession, logout, type Session } from '../api/auth'
import { errorMessage, UNAUTHORIZED_EVENT } from '../api/client'
import ChangePasswordForm from './ChangePasswordForm'
import LoginForm from './LoginForm'
import SetupForm from './SetupForm'
import { SessionContext } from './useSession'

// Uygulamanın kapısı. Giriş yapılmamışsa sayfalar hiç çizilmez; adres değişmediği için girişten sonra kullanıcı
// istediği sayfada (ör. kendisine gönderilen /runs linkinde) devam eder.
export default function SessionGate({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    getSession().then(setSession).catch((e) => setError(errorMessage(e)))
    // Oturum süresi dolunca herhangi bir istek 401 alır; client.ts haber verir, biz giriş ekranına döneriz.
    const onUnauthorized = () => setSession((current) => (current?.user ? { setupRequired: false, user: null } : current))
    window.addEventListener(UNAUTHORIZED_EVENT, onUnauthorized)
    return () => window.removeEventListener(UNAUTHORIZED_EVENT, onUnauthorized)
  }, [])

  async function signOut() {
    await logout()
    setSession({ setupRequired: false, user: null })
  }

  if (error) return <Centered><div className="alert alert-subtle-danger" role="alert">{error}</div></Centered>
  if (session === null) return <Centered><p className="text-center text-muted">Yükleniyor…</p></Centered>
  if (session.setupRequired) return <Centered><SetupForm onDone={setSession} /></Centered>
  if (session.user === null) return <Centered><LoginForm onDone={setSession} /></Centered>
  if (session.user.mustChangePassword) {
    return (
      <Centered>
        <div className="card border-0">
          <div className="card-body p-6">
            <h1 className="mb-1 text-xl font-bold">Yeni şifre belirleyin</h1>
            <p className="mb-5 text-sm text-muted">
              Hoş geldiniz, {session.user.displayName}. Şu anki şifrenizi yönetici belirledi; devam etmek için
              yalnızca sizin bildiğiniz bir şifre seçin.
            </p>
            <ChangePasswordForm username={session.user.username} onDone={setSession} />
            <button type="button" className="btn btn-text-primary btn-sm mt-3" onClick={() => void signOut()}>Çıkış yap</button>
          </div>
        </div>
      </Centered>
    )
  }
  return <SessionContext value={{ user: session.user, setSession, signOut }}>{children}</SessionContext>
}

function Centered({ children }: { children: ReactNode }) {
  return (
    <main className="flex min-h-dvh items-center justify-center p-4">
      <div className="w-full max-w-md">
        <div className="mb-6 flex items-center justify-center gap-2 text-xl font-bold">
          <img src="/logo.svg" alt="" className="size-9" /> Demir TestHub
        </div>
        {children}
      </div>
    </main>
  )
}
