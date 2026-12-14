import { ArrowLeft } from 'lucide-react'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router'
import type { ApiEndpoint } from '../api/apiSpecs'
import { ApiError, errorMessage } from '../api/client'
import {
  createEnvironment,
  deleteEnvironment,
  listEnvironments,
  updateEnvironment,
  type Environment,
} from '../api/environments'
import { getProject, type Project } from '../api/projects'
import { listTestCases, type TestCase } from '../api/testCases'
import ApiSpecsSection from '../components/ApiSpecsSection'
import CredentialForm, { authTypeLabels } from '../components/CredentialForm'
import ExplorerSection, { type ExplorerSeed } from '../components/ExplorerSection'
import RunHistorySection from '../components/RunHistorySection'
import ScenariosSection from '../components/ScenariosSection'
import SchedulesSection from '../components/SchedulesSection'
import TestSuitesSection from '../components/TestSuitesSection'
import TestCasesSection from '../components/TestCasesSection'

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
  const [testCases, setTestCases] = useState<TestCase[]>([])
  const [loading, setLoading] = useState(true)
  const [notFound, setNotFound] = useState(false)
  const [error, setError] = useState<string | null>(null)

  // Form alanları
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [baseUrl, setBaseUrl] = useState('')
  const [saving, setSaving] = useState(false)

  // Kimlik bilgisi formu hangi ortam için açık? null → kapalı.
  const [credentialEnvId, setCredentialEnvId] = useState<number | null>(null)
  // Listeden o ortamı bul. Liste yenilenince form da güncel ortam bilgisini görür.
  const credentialEnv = environments.find((env) => env.id === credentialEnvId) ?? null

  // API Explorer'a "Dene" (endpoint) ya da "Aç" (kayıtlı test) ile aktarılan istek. version her tıklamada
  // artar; Explorer'ın key'i olarak kullanıyoruz, böylece aynı öğeye tekrar basılsa bile form sıfırdan kurulur.
  const [explorerSeed, setExplorerSeed] = useState<ExplorerSeed & { version: number }>({ version: 0 })
  // useRef ile Explorer kartının DOM elemanına erişip "Dene"ye basılınca oraya kaydırıyoruz.
  const explorerRef = useRef<HTMLDivElement>(null)

  // Her test/senaryo/takım çalıştırmasında artar; geçmiş bölümü bunu görünce listesini yeniler.
  const [runCount, setRunCount] = useState(0)
  const handleRan = () => setRunCount((c) => c + 1)

  function openInExplorer(seed: ExplorerSeed) {
    setExplorerSeed({ ...seed, version: explorerSeed.version + 1 })
    // setTimeout(…, 0): React yeni Explorer'ı ekrana çizdikten sonra kaydır.
    setTimeout(() => explorerRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' }), 0)
  }

  async function refreshEnvironments() {
    setEnvironments(await listEnvironments(projectId))
  }

  async function refreshTestCases() {
    setTestCases(await listTestCases(projectId))
  }

  // Sayfa açıldığında ve adresteki projectId değiştiğinde çalışır.
  // Sondaki [projectId]: "bu değer değişirse tekrar çalış" demek. ([] olsaydı sadece ilk açılışta çalışırdı.)
  useEffect(() => {
    async function load() {
      try {
        // Promise.all: iki isteği AYNI ANDA gönderir, ikisi de bitince devam eder.
        // Sırayla await etseydik ikincisi birincinin bitmesini boşuna beklerdi.
        const [loadedProject, loadedEnvironments, loadedTestCases] = await Promise.all([
          getProject(projectId),
          listEnvironments(projectId),
          listTestCases(projectId),
        ])
        setProject(loadedProject)
        setEnvironments(loadedEnvironments)
        setTestCases(loadedTestCases)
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
    return <p className="text-muted">Yükleniyor…</p>
  }
  if (notFound || project === null) {
    return (
      <>
        {error ? (
          <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>
        ) : (
          <p>Proje bulunamadı.</p>
        )}
        <Link to="/" className="link link-primary">← Projelere dön</Link>
      </>
    )
  }

  return (
    <>
      <Link to="/" className="link link-neutral link-hover mb-2 inline-flex items-center gap-1 text-sm">
        <ArrowLeft size={16} /> Projeler
      </Link>
      <h1 className="mb-1 text-2xl font-bold">{project.name}</h1>
      {project.description && <p className="text-muted">{project.description}</p>}

      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <h2 className="card-title mb-4 text-lg">Ortamlar</h2>

          {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

          <form onSubmit={handleSubmit} className="mb-6 flex flex-wrap items-end gap-4">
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
          </form>

          {environments.length === 0 ? (
            <p className="mb-0 text-muted">Bu projenin henüz ortamı yok.</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="table whitespace-nowrap">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Ad</th>
                    <th scope="col">Base URL</th>
                    <th scope="col">Kimlik bilgisi</th>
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
                      <td className="text-muted">{new Date(environment.updatedAt).toLocaleString('tr-TR')}</td>
                      <td className="pe-0 text-end">
                        <button className="btn btn-text-primary btn-sm" onClick={() => setCredentialEnvId(environment.id)}>
                          Kimlik bilgisi
                        </button>
                        <button className="btn btn-text-primary btn-sm" onClick={() => startEdit(environment)}>
                          Düzenle
                        </button>
                        <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(environment)}>
                          Sil
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {credentialEnv && (
            <CredentialForm
              // key: başka bir ortama geçilince React formu sıfırdan kursun (eski ortamın alanları kalmasın).
              key={credentialEnv.id}
              projectId={projectId}
              environment={credentialEnv}
              onChanged={refreshEnvironments}
              onClose={() => setCredentialEnvId(null)}
            />
          )}
        </div>
      </div>

      <ApiSpecsSection projectId={projectId} onTryEndpoint={(endpoint: ApiEndpoint) => openInExplorer({ endpoint })} />

      <TestCasesSection
        projectId={projectId}
        environments={environments}
        testCases={testCases}
        onOpen={(testCase) => openInExplorer({ testCase })}
        onChanged={refreshTestCases}
        onRan={handleRan}
      />

      <ScenariosSection projectId={projectId} environments={environments} testCases={testCases} onRan={handleRan} />

      <TestSuitesSection projectId={projectId} environments={environments} testCases={testCases} onRan={handleRan} />

      <SchedulesSection projectId={projectId} environments={environments} />

      <RunHistorySection projectId={projectId} refreshKey={runCount} />

      <div ref={explorerRef}>
        <ExplorerSection
          key={explorerSeed.version}
          projectId={projectId}
          environments={environments}
          seed={explorerSeed}
          // Hata olursa sessizce geç: kayıt zaten başarılı, liste bir sonraki açılışta güncellenir.
          onTestCaseSaved={() => void refreshTestCases().catch(() => {})}
        />
      </div>
    </>
  )
}
