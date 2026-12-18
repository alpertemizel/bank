import { useEffect, useState, type FormEvent } from 'react'
import { roleLabels, type ProjectRole } from '../api/auth'
import { errorMessage } from '../api/client'
import { listMembers, removeMember, saveMember, type Member } from '../api/users'

const roles: { role: ProjectRole; can: string }[] = [
  { role: 'VIEWER', can: 'testleri, sonuçları ve geçmişi görür' },
  { role: 'EDITOR', can: 'ayrıca test ve senaryo yazar, çalıştırır, API Explorer kullanır' },
  { role: 'ADMIN', can: 'ayrıca ortamları, kimlik bilgilerini ve üyeleri yönetir' },
]

// API sayfasının "Üyeler" sekmesi (yalnızca bu API'nin yöneticisi görür): kim, hangi rolde.
export default function MembersSection({ projectId }: { projectId: number }) {
  const [members, setMembers] = useState<Member[] | null>(null)
  const [username, setUsername] = useState('')
  const [role, setRole] = useState<ProjectRole>('VIEWER')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    listMembers(projectId).then(setMembers).catch((e) => setError(errorMessage(e)))
  }, [projectId])

  async function act(work: () => Promise<unknown>): Promise<boolean> {
    setBusy(true)
    setError(null)
    try {
      await work()
      setMembers(await listMembers(projectId))
      return true
    } catch (e) {
      setError(errorMessage(e))
      return false
    } finally {
      setBusy(false)
    }
  }

  async function handleAdd(event: FormEvent) {
    event.preventDefault()
    if (await act(() => saveMember(projectId, username, role))) setUsername('')
  }

  function handleRemove(member: Member) {
    if (!confirm(`"${member.username}" bu API'nin üyeliğinden çıkarılsın mı? API'yi artık göremez.`)) return
    void act(() => removeMember(projectId, member.userId))
  }

  return (
    <div className="card border-0">
      <div className="card-body p-5">
        <h2 className="card-title mb-3 text-lg">Üyeler</h2>
        <ul className="mb-5 list-none ps-0 text-sm text-muted">
          {roles.map((r) => (
            <li key={r.role}><span className="font-semibold text-default">{roleLabels[r.role]}</span>: {r.can}</li>
          ))}
        </ul>

        {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

        <form onSubmit={handleAdd} className="mb-6 flex flex-wrap items-end gap-4">
          <div className="form-field w-full sm:w-64">
            <label htmlFor="memberUsername" className="form-label">Kullanıcı adı</label>
            <input id="memberUsername" className="form-control" autoComplete="off" autoCapitalize="none" required maxLength={50}
              value={username} onChange={(e) => setUsername(e.target.value)} />
          </div>
          <div className="form-field">
            <label htmlFor="memberRole" className="form-label">Rol</label>
            <select id="memberRole" className="form-select" value={role} onChange={(e) => setRole(e.target.value as ProjectRole)}>
              {roles.map((r) => <option key={r.role} value={r.role}>{roleLabels[r.role]}</option>)}
            </select>
          </div>
          <button type="submit" className="btn btn-primary" disabled={busy}>Üye ekle</button>
        </form>

        {members === null ? (
          !error && <p className="mb-0 text-muted">Yükleniyor…</p>
        ) : members.length === 0 ? (
          <p className="mb-0 text-muted">Henüz üye yok. Bu API'yi şu an yalnızca sistem yöneticileri görüyor.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="table whitespace-nowrap">
              <thead>
                <tr>
                  <th scope="col" className="ps-0">Kullanıcı</th>
                  <th scope="col">Ad soyad</th>
                  <th scope="col">Rol</th>
                  <th scope="col"></th>
                </tr>
              </thead>
              <tbody>
                {members.map((member) => (
                  <tr key={member.userId}>
                    <td className="ps-0 font-semibold">
                      {member.username}
                      {!member.enabled && <span className="badge badge-subtle-neutral ms-2 font-normal">hesabı kapalı</span>}
                    </td>
                    <td>{member.displayName}</td>
                    <td>
                      <select className="form-select form-select-sm w-auto" aria-label={`${member.username} rolü`} value={member.role}
                        disabled={busy || !member.enabled}
                        onChange={(e) => void act(() => saveMember(projectId, member.username, e.target.value as ProjectRole))}>
                        {roles.map((r) => <option key={r.role} value={r.role}>{roleLabels[r.role]}</option>)}
                      </select>
                    </td>
                    <td className="pe-0 text-end">
                      <button className="btn btn-text-danger btn-sm" disabled={busy} onClick={() => handleRemove(member)}>Çıkar</button>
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
