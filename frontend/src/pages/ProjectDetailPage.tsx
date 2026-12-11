import { useEffect, useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router'
import { ApiError, errorMessage } from '../api/client'
import {
  createEnvironment,
  deleteEnvironment,
  listEnvironments,
  updateEnvironment,
  type Environment,
} from '../api/environments'
import { getProject, type Project } from '../api/projects'
import ApiSpecsSection from '../components/ApiSpecsSection'

// "/projects/:projectId" sayfası: projenin bilgileri ve ortamları (DEV, TEST, UAT...).
//
// Ortam ekleme ve düzenleme için TEK bir form kullanıyoruz:
// - editingId === null  → form "yeni ortam ekle" modunda
// - editingId === 5     → form 5 numaralı ortamı düzenliyor
export default function ProjectDetailPage() {
  // useParams: adresteki değişken parçaları okur. /projects/3 → { projectId: "3" }.
  // Adresten gelen her şey metindir (string); Number(...) ile sayıya çeviriyoruz.
  const { projectId: projectIdParam } = useParams()
  const projectId = Number(projectIdParam)

  const [project, setProject] = useState<Project | null>(null)
  const [environments, setEnvironments] = useState<Environment[]>([])
  const [loading, setLoading] = useState(true)
  const [notFound, setNotFound] = useState(false)
  const [error, setError] = useState<string | null>(null)

  // Form alanları
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [baseUrl, setBaseUrl] = useState('')
  const [saving, setSaving] = useState(false)

  async function refreshEnvironments() {
    setEnvironments(await listEnvironments(projectId))
  }

  // Sayfa açıldığında ve adresteki projectId değiştiğinde çalışır.
  // Sondaki [projectId]: "bu değer değişirse tekrar çalış" demek. ([] olsaydı sadece ilk açılışta çalışırdı.)
  useEffect(() => {
    async function load() {
      try {
        // Promise.all: iki isteği AYNI ANDA gönderir, ikisi de bitince devam eder.
        // Sırayla await etseydik ikincisi birincinin bitmesini boşuna beklerdi.
        const [loadedProject, loadedEnvironments] = await Promise.all([
          getProject(projectId),
          listEnvironments(projectId),
        ])
        setProject(loadedProject)
        setEnvironments(loadedEnvironments)
        setError(null)
      } catch (e) {
        if (e instanceof ApiError && e.status === 404) {
          setNotFound(true)
        } else {
          setError(errorMessage(e))
        }
      } finally {
        setLoading(false)
      }
    }
    void load()
  }, [projectId])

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
      await refreshEnvironments()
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
      await refreshEnvironments()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  // "Erken dönüş" (early return): özel durumları en başta halledip asıl ekranı sade tutuyoruz.
  if (loading) {
    return <p>Yükleniyor…</p>
  }
  if (notFound || project === null) {
    return (
      <>
        {error ? <p className="error" role="alert">{error}</p> : <p>Proje bulunamadı.</p>}
        <Link to="/">← Projelere dön</Link>
      </>
    )
  }

  return (
    <>
      <p>
        <Link to="/">← Projeler</Link>
      </p>
      <h2>{project.name}</h2>
      {project.description && <p className="muted">{project.description}</p>}

      <h3>Ortamlar</h3>

      {error && <p className="error" role="alert">{error}</p>}

      <form onSubmit={handleSubmit} className="card">
        <label>
          Ortam adı
          <input
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="DEV, TEST, UAT"
            maxLength={50}
            required
          />
        </label>
        <label>
          Base URL
          <input
            type="url"
            value={baseUrl}
            onChange={(e) => setBaseUrl(e.target.value)}
            placeholder="https://payhub-dev.demir.local"
            maxLength={500}
            required
            className="wide"
          />
        </label>
        <button type="submit" disabled={saving}>
          {saving ? 'Kaydediliyor…' : editingId === null ? 'Ortam ekle' : 'Kaydet'}
        </button>
        {editingId !== null && (
          <button type="button" className="secondary" onClick={resetForm}>Vazgeç</button>
        )}
      </form>

      {environments.length === 0 ? (
        <p className="muted">Bu projenin henüz ortamı yok.</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>Ad</th>
              <th>Base URL</th>
              <th>Son güncelleme</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {environments.map((environment) => (
              <tr key={environment.id} className={environment.id === editingId ? 'editing' : undefined}>
                <td><strong>{environment.name}</strong></td>
                <td><code>{environment.baseUrl}</code></td>
                <td>{new Date(environment.updatedAt).toLocaleString('tr-TR')}</td>
                <td className="actions">
                  <button className="secondary" onClick={() => startEdit(environment)}>Düzenle</button>
                  <button className="danger" onClick={() => handleDelete(environment)}>Sil</button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      <ApiSpecsSection projectId={projectId} />
    </>
  )
}
