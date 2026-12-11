import { useEffect, useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../api/client'
import { createProject, deleteProject, listProjects, type Project } from '../api/projects'

// Ana sayfa ("/"): proje listesi, proje ekleme ve silme.
// Önceden App.tsx'in içindeydi; sayfa sayısı artınca her sayfa pages/ klasöründe kendi dosyasına taşındı.
export default function ProjectsPage() {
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
    if (!confirm(`"${project.name}" projesi ve tüm ortamları silinsin mi?`)) {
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
      <h2>Projeler</h2>

      {error && <p className="error" role="alert">{error}</p>}

      <form onSubmit={handleSubmit} className="card">
        <label>
          Proje adı
          <input value={name} onChange={(e) => setName(e.target.value)} maxLength={100} required />
        </label>
        <label>
          Açıklama
          <input value={description} onChange={(e) => setDescription(e.target.value)} maxLength={1000} />
        </label>
        <button type="submit" disabled={saving}>{saving ? 'Kaydediliyor…' : 'Proje ekle'}</button>
      </form>

      {loading ? (
        <p>Yükleniyor…</p>
      ) : projects.length === 0 ? (
        <p className="muted">Henüz proje yok.</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>Ad</th>
              <th>Açıklama</th>
              <th>Oluşturulma</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {/* map: diziyi her eleman için bir satıra çevirir. key, React'in satırları ayırt etmesi için gerekir. */}
            {projects.map((project) => (
              <tr key={project.id}>
                <td>
                  {/* Link: sayfayı yeniden yüklemeden adresi değiştirir; React Router yeni sayfayı çizer. */}
                  <Link to={`/projects/${project.id}`}>{project.name}</Link>
                </td>
                <td>{project.description ?? <span className="muted">—</span>}</td>
                <td>{new Date(project.createdAt).toLocaleString('tr-TR')}</td>
                <td className="actions">
                  <button className="danger" onClick={() => handleDelete(project)}>Sil</button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </>
  )
}
