import { ArrowLeft, ArrowRight } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Link, NavLink, useNavigate, useParams } from 'react-router'
import type { ApiEndpoint } from '../api/apiSpecs'
import { ApiError, errorMessage } from '../api/client'
import { listEnvironments, type Environment } from '../api/environments'
import { getProject, type Project } from '../api/projects'
import { listTestCases, type TestCase } from '../api/testCases'
import ApiSpecsSection from '../components/ApiSpecsSection'
import EnvironmentsSection from '../components/EnvironmentsSection'
import ExplorerSection, { type ExplorerSeed } from '../components/ExplorerSection'
import MembersSection from '../components/MembersSection'
import TestCasesSection from '../components/TestCasesSection'
import { useSession } from '../session/useSession'

// Projenin sekmeleri. key adreste görünür: /projects/3/explorer. Sekme adreste olunca sayfa yenilense de
// aynı sekme açılır ve bir sekmeye doğrudan link verilebilir. needs: sekmeyi görmek için gereken yetki.
const tabs = [
  { key: 'ortamlar', label: 'Ortamlar', needs: 'VIEW' },
  { key: 'api', label: 'API tanımı', needs: 'VIEW' },
  { key: 'explorer', label: 'API Explorer', needs: 'EDIT' },
  { key: 'testler', label: 'Testler', needs: 'VIEW' },
  { key: 'uyeler', label: 'Üyeler', needs: 'MANAGE' },
] as const

// "as const" sayesinde TabKey yalnızca bu dört metinden biri olabilir ('ortamlar' | 'api' | ...).
type TabKey = (typeof tabs)[number]['key']

// "/projects/:projectId/:tab?" sayfası: bir projenin (mikroservisin) kendi işleri. Ortamlar, API tanımı
// (Swagger), API Explorer ve kayıtlı testler. Birden çok projeyi birleştiren senaryo, takım, zamanlama ve
// geçmiş bu sayfada değil; menüdeki "Test senaryoları" altında.
export default function ProjectDetailPage() {
  // useParams: adresteki değişken parçaları okur. /projects/3/testler → { projectId: "3", tab: "testler" }.
  // Adresten gelen her şey metindir (string); Number(...) ile sayıya çeviriyoruz.
  const { projectId: projectIdParam, tab: tabParam } = useParams()
  const projectId = Number(projectIdParam)
  const { can } = useSession()
  const visibleTabs = tabs.filter((t) => can(t.needs, projectId))
  // Tanımsız, bilinmeyen ya da yetki yetmeyen sekme → ilk sekme.
  const tab: TabKey = visibleTabs.find((t) => t.key === tabParam)?.key ?? 'ortamlar'
  const navigate = useNavigate()

  const [project, setProject] = useState<Project | null>(null)
  const [environments, setEnvironments] = useState<Environment[]>([])
  const [testCases, setTestCases] = useState<TestCase[]>([])
  const [loading, setLoading] = useState(true)
  const [notFound, setNotFound] = useState(false)
  const [error, setError] = useState<string | null>(null)

  // API Explorer'a "Dene" (endpoint) ya da "Aç" (kayıtlı test) ile aktarılan istek. version her tıklamada
  // artar; Explorer'ın key'i olarak kullanıyoruz, böylece aynı öğeye tekrar basılsa bile form sıfırdan kurulur.
  const [explorerSeed, setExplorerSeed] = useState<ExplorerSeed & { version: number }>({ version: 0 })

  function openInExplorer(seed: ExplorerSeed) {
    setExplorerSeed({ ...seed, version: explorerSeed.version + 1 })
    navigate(`/projects/${projectId}/explorer`)
    // Önceki sekmede aşağı kaydırılmışsa Explorer'ın başı görünsün.
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  async function refreshEnvironments() {
    setEnvironments(await listEnvironments(projectId))
  }

  async function refreshTestCases() {
    setTestCases(await listTestCases(projectId))
  }

  // Sayfa açıldığında ve adresteki projectId değiştiğinde çalışır (sekme değişince değil).
  // Sondaki [projectId]: "bu değer değişirse tekrar çalış" demek. ([] olsaydı sadece ilk açılışta çalışırdı.)
  useEffect(() => {
    async function load() {
      try {
        // Promise.all: istekleri AYNI ANDA gönderir, hepsi bitince devam eder.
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
          <p>API bulunamadı.</p>
        )}
        <Link to="/" className="link link-primary">← API'lere dön</Link>
      </>
    )
  }

  return (
    <>
      <Link to="/" className="link link-neutral link-hover mb-2 inline-flex items-center gap-1 text-sm">
        <ArrowLeft size={16} /> API'ler
      </Link>
      <h1 className="mb-1 text-2xl font-bold">{project.name}</h1>
      {project.description && <p className="text-muted">{project.description}</p>}

      {/* Sekmeler birer link: tıklanınca adres değişir, sayfa yeniden yüklenmez. */}
      <nav className="nav nav-underline mt-6 mb-6 border-b border-subtle" aria-label="API bölümleri">
        {visibleTabs.map((t) => (
          <NavLink
            key={t.key}
            to={`/projects/${projectId}/${t.key}`}
            className={`nav-link px-4 py-2 ${t.key === tab ? 'active font-semibold' : 'text-muted'}`}
            // Ekran okuyucuya "seçili sekme bu" demek için.
            aria-current={t.key === tab ? 'page' : undefined}
          >
            {t.label}
            {t.key === 'ortamlar' && <span className="ms-1 text-muted">({environments.length})</span>}
            {t.key === 'testler' && <span className="ms-1 text-muted">({testCases.length})</span>}
          </NavLink>
        ))}
      </nav>

      {/* Sekmeler gizlenir ama ekrandan kaldırılmaz (hidden): Explorer'da yarım kalan istek, açık form
          gibi durumlar sekme değiştirince kaybolmasın. */}
      <div hidden={tab !== 'ortamlar'}>
        <EnvironmentsSection projectId={projectId} environments={environments} onChanged={refreshEnvironments} />
      </div>

      <div hidden={tab !== 'api'}>
        <ApiSpecsSection projectId={projectId} onTryEndpoint={(endpoint: ApiEndpoint) => openInExplorer({ endpoint })} />
      </div>

      {can('EDIT', projectId) && <div hidden={tab !== 'explorer'}>
        <ExplorerSection
          key={explorerSeed.version}
          projectId={projectId}
          environments={environments}
          seed={explorerSeed}
          // Hata olursa sessizce geç: kayıt zaten başarılı, liste bir sonraki açılışta güncellenir.
          onTestCaseSaved={() => void refreshTestCases().catch(() => {})}
        />
      </div>}

      {tab === 'uyeler' && <MembersSection key={projectId} projectId={projectId} />}

      <div hidden={tab !== 'testler'}>
        <TestCasesSection
          projectId={projectId}
          environments={environments}
          testCases={testCases}
          onOpen={(testCase) => openInExplorer({ testCase })}
          onChanged={refreshTestCases}
        />
        <div className="mt-4 flex flex-wrap items-center gap-x-4 gap-y-2 text-sm text-muted">
          Testleri sıraya dizmek, toplu ya da zamanlanmış çalıştırmak için:
          <Link to="/scenarios" className="link link-primary inline-flex items-center gap-1">
            Senaryolar <ArrowRight size={14} />
          </Link>
          <Link to="/test-suites" className="link link-primary inline-flex items-center gap-1">
            Test setleri <ArrowRight size={14} />
          </Link>
          <Link to={`/runs?projectId=${projectId}`} className="link link-primary inline-flex items-center gap-1">
            Bu API'nin çalıştırma geçmişi <ArrowRight size={14} />
          </Link>
        </div>
      </div>
    </>
  )
}
