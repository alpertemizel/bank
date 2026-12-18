import { Plus } from 'lucide-react'
import { useEffect, useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import { createUser, listUsers, resetPassword, updateUser, type User } from '../api/users'
import { useSession } from '../session/useSession'

// "/users": kullanıcı yönetimi, yalnızca sistem yöneticisi. Burada hesap açılır; hangi API'de hangi rolde olduğu
// o API'nin "Üyeler" sekmesinden verilir.
//
// Kullanıcı silinmez, kapatılır: denetim kaydındaki adının kime ait olduğu belli kalsın.
export default function UsersPage() {
  const { user: me } = useSession()
  const [users, setUsers] = useState<User[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [message, setMessage] = useState<string | null>(null)

  // Tek form, üç iş: yeni kullanıcı, düzenleme, şifre sıfırlama. null → form kapalı.
  const [form, setForm] = useState<{ mode: 'create' } | { mode: 'edit' | 'password'; user: User } | null>(null)
  const [username, setUsername] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [password, setPassword] = useState('')
  const [admin, setAdmin] = useState(false)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    listUsers().then(setUsers).catch((e) => setError(errorMessage(e)))
  }, [])

  function open(next: NonNullable<typeof form>) {
    setForm(next)
    setUsername('')
    setPassword('')
    setDisplayName(next.mode === 'create' ? '' : next.user.displayName)
    setAdmin(next.mode === 'create' ? false : next.user.admin)
    setError(null)
    setMessage(null)
  }

  // Kaydet, listeyi yenile, sonucu söyle.
  async function act(work: () => Promise<unknown>, done: string) {
    setSaving(true)
    setError(null)
    setMessage(null)
    try {
      await work()
      setUsers(await listUsers())
      setForm(null)
      setPassword('')
      setMessage(done)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  function handleSubmit(event: FormEvent) {
    event.preventDefault()
    if (form === null) return
    if (form.mode === 'create') {
      void act(() => createUser({ username, displayName, password, admin }),
        `"${username.toLowerCase()}" oluşturuldu. Geçici şifreyi kendisine iletin; ilk girişte değiştirmesi istenecek.`)
    } else if (form.mode === 'edit') {
      void act(() => updateUser(form.user.id, { displayName, admin, enabled: form.user.enabled }), 'Kaydedildi.')
    } else {
      void act(() => resetPassword(form.user.id, password),
        `"${form.user.username}" için geçici şifre belirlendi. Açık oturumları kapatıldı, erişim anahtarları silindi.`)
    }
  }

  function toggle(user: User) {
    if (user.enabled && !confirm(`"${user.username}" hesabı kapatılsın mı? Açık oturumu hemen kapanır, erişim anahtarları çalışmaz.`)) return
    void act(() => updateUser(user.id, { displayName: user.displayName, admin: user.admin, enabled: !user.enabled }),
      `"${user.username}" hesabı ${user.enabled ? 'kapatıldı' : 'açıldı'}.`)
  }

  return (
    <>
      <h1 className="mb-2 text-2xl font-bold">Kullanıcılar</h1>
      <p className="mb-6 text-muted">
        Hesaplar burada açılır. Kimin hangi API'de ne yapabileceği (izleyici, editör, yönetici) API'nin kendi
        sayfasındaki "Üyeler" sekmesinden verilir.
      </p>

      <div className="card border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="card-title text-lg">Tüm kullanıcılar</h2>
            {form === null && me.admin && (
              <button className="btn btn-outline-primary btn-sm inline-flex items-center gap-1" onClick={() => open({ mode: 'create' })}>
                <Plus size={14} /> Yeni kullanıcı
              </button>
            )}
          </div>

          {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}
          {message && <div className="alert alert-subtle-success mb-4" role="status">{message}</div>}

          {form && (
            <form onSubmit={handleSubmit} className="mb-6 rounded-md border border-subtle p-4">
              <h3 className="mb-3 font-semibold">
                {form.mode === 'create' ? 'Yeni kullanıcı'
                  : form.mode === 'edit' ? `${form.user.username}: düzenle` : `${form.user.username}: şifreyi sıfırla`}
              </h3>
              <div className="mb-4 grid gap-4 sm:grid-cols-2">
                {form.mode === 'create' && (
                  <div className="form-field">
                    <label htmlFor="userName" className="form-label">Kullanıcı adı</label>
                    <input id="userName" className="form-control" autoComplete="off" autoCapitalize="none" required maxLength={50}
                      value={username} onChange={(e) => setUsername(e.target.value)} placeholder="ayse.yilmaz" />
                  </div>
                )}
                {form.mode !== 'password' && (
                  <div className="form-field">
                    <label htmlFor="userDisplayName" className="form-label">Ad soyad</label>
                    <input id="userDisplayName" className="form-control" autoComplete="off" required maxLength={100}
                      value={displayName} onChange={(e) => setDisplayName(e.target.value)} />
                  </div>
                )}
                {form.mode !== 'edit' && (
                  <div className="form-field">
                    <label htmlFor="userPassword" className="form-label">Geçici şifre</label>
                    <input id="userPassword" type="password" className="form-control" autoComplete="new-password" required
                      minLength={12} maxLength={72} value={password} onChange={(e) => setPassword(e.target.value)} />
                    <div className="mt-1 text-sm text-muted">En az 12 karakter. Kullanıcı ilk girişte kendi şifresini seçer.</div>
                  </div>
                )}
              </div>
              {form.mode !== 'password' && (
                <label className="mb-4 flex items-start gap-2">
                  <input type="checkbox" className="form-check-input mt-1" checked={admin} onChange={(e) => setAdmin(e.target.checked)} />
                  <span>
                    Sistem yöneticisi
                    <span className="block text-sm text-muted">Bütün API'lerde her şeyi yapabilir; kullanıcıları yönetir.</span>
                  </span>
                </label>
              )}
              <div className="flex gap-2">
                <button type="submit" className="btn btn-primary" disabled={saving}>{saving ? 'Kaydediliyor…' : 'Kaydet'}</button>
                <button type="button" className="btn btn-outline-neutral" onClick={() => setForm(null)}>Vazgeç</button>
              </div>
            </form>
          )}

          {users === null ? (
            !error && <p className="mb-0 text-muted">Yükleniyor…</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="table whitespace-nowrap">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Kullanıcı</th>
                    <th scope="col">Ad soyad</th>
                    <th scope="col">Durum</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {users.map((user) => (
                    <tr key={user.id}>
                      <td className="ps-0 font-semibold">
                        {user.username}
                        {user.admin && <span className="badge badge-subtle-info ms-2 font-normal">sistem yöneticisi</span>}
                      </td>
                      <td>{user.displayName}</td>
                      <td>
                        {!user.enabled ? <span className="badge badge-subtle-neutral">kapalı</span>
                          : user.mustChangePassword ? <span className="badge badge-subtle-warning">geçici şifrede</span>
                            : <span className="badge badge-subtle-success">açık</span>}
                      </td>
                      <td className="pe-0 text-end">
                        <button className="btn btn-text-primary btn-sm" onClick={() => open({ mode: 'edit', user })}>Düzenle</button>
                        {/* Kendi şifresi Hesabım sayfasından değişir; kendi hesabını kapatmak da kendini dışarıda bırakır. */}
                        {user.id !== me.id && (
                          <>
                            <button className="btn btn-text-primary btn-sm" onClick={() => open({ mode: 'password', user })}>Şifre sıfırla</button>
                            <button className={`btn btn-sm ${user.enabled ? 'btn-text-danger' : 'btn-text-primary'}`} onClick={() => toggle(user)}>
                              {user.enabled ? 'Kapat' : 'Aç'}
                            </button>
                          </>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>
    </>
  )
}
