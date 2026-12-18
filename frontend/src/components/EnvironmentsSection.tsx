import { useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import {
  createEnvironment,
  deleteEnvironment,
  updateEnvironment,
  type Environment,
} from '../api/environments'
import CredentialForm, { authTypeLabels } from './CredentialForm'
import EnvironmentVariablesForm from './EnvironmentVariablesForm'
import { useSession } from '../session/useSession'

type Props = {
  projectId: number
  environments: Environment[]
  // Ortam eklenince/değişince/silinince sayfa listeyi yeniden yükler (Explorer ve Testler de aynı listeyi kullanır).
  onChanged: () => Promise<void>
}

// Proje sayfasının "Ortamlar" sekmesi: DEV, TEST, UAT... ve her birinin kimlik bilgisi ve değişkenleri ({{env.ad}}).
//
// Ortam ekleme ve düzenleme için TEK bir form kullanıyoruz:
// - editingId === null  → form "yeni ortam ekle" modunda
// - editingId === 5     → form 5 numaralı ortamı düzenliyor
export default function EnvironmentsSection({ projectId, environments, onChanged }: Props) {
  const [error, setError] = useState<string | null>(null)
  // Ortamları yalnızca API'nin yöneticisi değiştirir; diğer roller listeyi görür.
  const canManage = useSession().can('MANAGE', projectId)

  // Form alanları
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [baseUrl, setBaseUrl] = useState('')
  const [saving, setSaving] = useState(false)

  // Kimlik bilgisi formu hangi ortam için açık? null → kapalı.
  const [credentialEnvId, setCredentialEnvId] = useState<number | null>(null)
  // Listeden o ortamı bul. Liste yenilenince form da güncel ortam bilgisini görür.
  const credentialEnv = environments.find((env) => env.id === credentialEnvId) ?? null
  // Değişken formu hangi ortam için açık? Kimlik bilgisi formuyla aynı anda yalnızca biri açık.
  const [variablesEnvId, setVariablesEnvId] = useState<number | null>(null)
  const variablesEnv = environments.find((env) => env.id === variablesEnvId) ?? null

  function startEdit(environment: Environment) {
    setEditingId(environment.id)
    setName(environment.name)
    setBaseUrl(environment.baseUrl)
    setError(null)
  }

  function resetForm() {
    setEditingId(null)
    setName('')
    setBaseUrl('')
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      const body = { name, baseUrl }
      if (editingId === null) {
        await createEnvironment(projectId, body)
      } else {
        await updateEnvironment(projectId, editingId, body)
      }
      resetForm()
      await onChanged()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  async function handleDelete(environment: Environment) {
    if (!confirm(`"${environment.name}" ortamı silinsin mi?`)) {
      return
    }
    try {
      await deleteEnvironment(projectId, environment.id)
      // Düzenlenmekte olan ortam silindiyse formu da temizle.
      if (editingId === environment.id) {
        resetForm()
      }
      await onChanged()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="card border-0">
      <div className="card-body p-5">
        <h2 className="card-title mb-4 text-lg">Ortamlar</h2>

        {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

        {canManage && <form onSubmit={handleSubmit} className="mb-6 flex flex-wrap items-end gap-4">
          <div className="form-field w-full sm:w-48">
            <label htmlFor="environmentName" className="form-label">Ortam adı</label>
            <input
              id="environmentName"
              className="form-control"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="DEV, TEST, UAT"
              maxLength={50}
              required
            />
          </div>
          <div className="form-field w-full sm:w-96">
            <label htmlFor="environmentBaseUrl" className="form-label">Base URL</label>
            <input
              id="environmentBaseUrl"
              type="url"
              className="form-control"
              value={baseUrl}
              onChange={(e) => setBaseUrl(e.target.value)}
              placeholder="https://payhub-dev.demir.local"
              maxLength={500}
              required
            />
          </div>
          <button type="submit" className="btn btn-primary" disabled={saving}>
            {saving ? 'Kaydediliyor…' : editingId === null ? 'Ortam ekle' : 'Kaydet'}
          </button>
          {editingId !== null && (
            <button type="button" className="btn btn-outline-neutral" onClick={resetForm}>Vazgeç</button>
          )}
        </form>}

        {environments.length === 0 ? (
          <p className="mb-0 text-muted">Bu API'nin henüz ortamı yok.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="table whitespace-nowrap">
              <thead>
                <tr>
                  <th scope="col" className="ps-0">Ad</th>
                  <th scope="col">Base URL</th>
                  <th scope="col">Kimlik bilgisi</th>
                  <th scope="col">Değişkenler</th>
                  <th scope="col">Son güncelleme</th>
                  <th scope="col"></th>
                </tr>
              </thead>
              <tbody>
                {environments.map((environment) => (
                  // table-active: düzenlenmekte olan satırı vurgular.
                  <tr key={environment.id} className={environment.id === editingId ? 'table-active' : undefined}>
                    <td className="ps-0 font-semibold">{environment.name}</td>
                    <td><code>{environment.baseUrl}</code></td>
                    <td>
                      {environment.credential ? (
                        <span className="flex items-center gap-2">
                          <span className="badge badge-subtle-success">
                            {authTypeLabels[environment.credential.authType]}
                          </span>
                          <code className="text-muted">{environment.credential.maskedSecret}</code>
                        </span>
                      ) : (
                        <span className="text-muted">Yok</span>
                      )}
                    </td>
                    {/* İlk üç ad, fazlası "+N"; hepsi üzerine gelince görünür. */}
                    <td className="text-muted" title={environment.variables.map((v) => v.name).join(', ')}>
                      {environment.variables.length === 0
                        ? 'Yok'
                        : environment.variables.slice(0, 3).map((v) => v.name).join(', ')
                          + (environment.variables.length > 3 ? ` +${environment.variables.length - 3}` : '')}
                    </td>
                    <td className="text-muted">{new Date(environment.updatedAt).toLocaleString('tr-TR')}</td>
                    <td className="pe-0 text-end">{canManage && <>
                      <button className="btn btn-text-primary btn-sm" onClick={() => {
                        setVariablesEnvId(null)
                        setCredentialEnvId(environment.id)
                      }}>
                        Kimlik bilgisi
                      </button>
                      <button className="btn btn-text-primary btn-sm" onClick={() => {
                        setCredentialEnvId(null)
                        setVariablesEnvId(environment.id)
                      }}>
                        Değişkenler
                      </button>
                      <button className="btn btn-text-primary btn-sm" onClick={() => startEdit(environment)}>
                        Düzenle
                      </button>
                      <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(environment)}>
                        Sil
                      </button>
                    </>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}

        {variablesEnv && (
          <EnvironmentVariablesForm
            key={variablesEnv.id}
            projectId={projectId}
            environment={variablesEnv}
            onChanged={onChanged}
            onClose={() => setVariablesEnvId(null)}
          />
        )}

        {credentialEnv && (
          <CredentialForm
            // key: başka bir ortama geçilince React formu sıfırdan kursun (eski ortamın alanları kalmasın).
            key={credentialEnv.id}
            projectId={projectId}
            environment={credentialEnv}
            onChanged={onChanged}
            onClose={() => setCredentialEnvId(null)}
          />
        )}
      </div>
    </div>
  )
}
