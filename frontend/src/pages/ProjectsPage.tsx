import { useEffect, useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../api/client'
import { createProject, deleteProject, listProjects, type Project } from '../api/projects'
import { useSession } from '../session/useSession'

// Ana sayfa ("/"): proje listesi, proje ekleme ve silme.
// Önceden App.tsx'in içindeydi; sayfa sayısı artınca her sayfa pages/ klasöründe kendi dosyasına taşındı.
export default function ProjectsPage() {
  // API ekleme ve silme yalnızca sistem yöneticisinde; liste ise kullanıcının rolü olan API'lerdir.
  const { user } = useSession()
  // useState: bileşenin "hafızası". Değer setX ile değişince React ekranı yeniden çizer.
  const [projects, setProjects] = useState<Project[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [saving, setSaving] = useState(false)

  async function refresh() {
    try {
      setProjects(await listProjects())
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setLoading(false)
    }
  }

  // useEffect(..., []): sayfa ilk açıldığında bir kez çalışır → projeleri backend'den çek.
  useEffect(() => {
    void refresh()
  }, [])

  async function handleSubmit(event: FormEvent) {
    // Formun varsayılan davranışı sayfayı yeniden yüklemektir; bunu engelliyoruz.
    event.preventDefault()
    setSaving(true)
    try {
      await createProject({ name, description: description || undefined })
      setName('')
      setDescription('')
      await refresh()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  async function handleDelete(project: Project) {
    if (!confirm(`"${project.name}" API'si ve tüm ortamları silinsin mi?`)) {
      return
    }
    try {
      await deleteProject(project.id)
      await refresh()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <>
      <h1 className="mb-6 text-2xl font-bold">API'ler</h1>

      {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

      {user.admin && <div className="card mb-6 border-0">
        <div className="card-body p-5">
          <h2 className="card-title mb-4 text-lg">Yeni API</h2>
          <form onSubmit={handleSubmit} className="flex flex-wrap items-end gap-4">
            <div className="form-field w-full sm:w-64">
              <label htmlFor="projectName" className="form-label">API adı</label>
              <input
                id="projectName"
                className="form-control"
                value={name}
                onChange={(e) => setName(e.target.value)}
                maxLength={100}
                required
              />
            </div>
            <div className="form-field w-full sm:w-96">
              <label htmlFor="projectDescription" className="form-label">Açıklama</label>
              <input
                id="projectDescription"
                className="form-control"
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                maxLength={1000}
              />
            </div>
            <button type="submit" className="btn btn-primary" disabled={saving}>
              {saving ? 'Kaydediliyor…' : 'API ekle'}
            </button>
          </form>
        </div>
      </div>}

      <div className="card border-0">
        <div className="card-body p-5">
          {loading ? (
            <p className="mb-0 text-muted">Yükleniyor…</p>
          ) : projects.length === 0 ? (
            <p className="mb-0 text-muted">
              {user.admin ? 'Henüz API yok.' : "Henüz hiçbir API'de rolünüz yok. API'nin yöneticisinden sizi üye eklemesini isteyin."}
            </p>
          ) : (
            // overflow-x-auto: tablo dar ekrana sığmazsa sayfa yerine sadece tablo yana kayar.
            <div className="overflow-x-auto">
              <table className="table whitespace-nowrap">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Ad</th>
                    <th scope="col">Açıklama</th>
                    <th scope="col">Oluşturulma</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {/* map: diziyi her eleman için bir satıra çevirir. key, React'in satırları ayırt etmesi için gerekir. */}
                  {projects.map((project) => (
                    <tr key={project.id}>
                      <td className="ps-0">
                        {/* Link: sayfayı yeniden yüklemeden adresi değiştirir; React Router yeni sayfayı çizer. */}
                        <Link to={`/projects/${project.id}`} className="link link-primary link-hover font-medium">
                          {project.name}
                        </Link>
                      </td>
                      <td className="whitespace-normal">{project.description ?? <span className="text-muted">—</span>}</td>
                      <td className="text-muted">{new Date(project.createdAt).toLocaleString('tr-TR')}</td>
                      <td className="pe-0 text-end">
                        {user.admin && (
                          <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(project)}>
                            Sil
                          </button>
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
