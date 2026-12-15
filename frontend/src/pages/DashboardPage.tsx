import { AlertTriangle, CheckCircle2, RefreshCw, XCircle } from 'lucide-react'
import { useEffect, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../api/client'
import { getDashboard, type Dashboard, type ProjectHealth } from '../api/dashboard'
import { listProjects, type Project } from '../api/projects'
import DailyRunsChart from '../components/charts/DailyRunsChart'
import ResponseTimeChart from '../components/charts/ResponseTimeChart'
import TestStatusBar from '../components/charts/TestStatusBar'
import { percent } from '../components/charts/chartUtils'

const PERIODS = [7, 30, 90] as const

const kindLabels = { TEST: 'Test', SCENARIO: 'Senaryo', SUITE: 'Test seti' } as const

function formatMs(value: number | null): string {
  return value === null ? '—' : `${value.toLocaleString('tr-TR')} ms`
}

function dateTime(iso: string): string {
  return new Date(iso).toLocaleString('tr-TR', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })
}

// Dashboard ("/dashboard"): genel test durumu, kalan testler, uygulama (proje) sağlığı, çalıştırma
// trendi ve yanıt süreleri. Üstteki filtreler (proje, dönem) sayfadaki HER şeyi birlikte değiştirir;
// bu yüzden kutucuklar ve grafikler hep aynı veri dilimini gösterir, sayılar birbiriyle tutar.
export default function DashboardPage() {
  const [projects, setProjects] = useState<Project[]>([])
  const [projectId, setProjectId] = useState<number | null>(null)
  const [days, setDays] = useState<number>(30)
  const [data, setData] = useState<Dashboard | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [reloadCount, setReloadCount] = useState(0)

  useEffect(() => {
    listProjects().then(setProjects).catch((e) => setError(errorMessage(e)))
  }, [])

  useEffect(() => {
    let ignore = false
    setLoading(true)
    getDashboard(projectId, days)
      .then((loaded) => {
        if (!ignore) {
          setData(loaded)
          setError(null)
        }
      })
      .catch((e) => {
        if (!ignore) setError(errorMessage(e))
      })
      .finally(() => {
        if (!ignore) setLoading(false)
      })
    return () => {
      ignore = true
    }
  }, [projectId, days, reloadCount])

  return (
    <>
      <h1 className="mb-1 text-2xl font-bold">Dashboard</h1>
      <p className="mb-5 text-muted">Test, senaryo ve test seti çalıştırmalarının özeti.</p>

      {/* Filtreler: tek satır, grafiklerin üstünde; aşağıdaki her şeyi kapsar. */}
      <div className="mb-5 flex flex-wrap items-end gap-3">
        <div className="form-field w-full sm:w-56">
          <label htmlFor="dashboardProject" className="form-label">API</label>
          <select
            id="dashboardProject"
            className="form-select"
            value={projectId ?? ''}
            onChange={(e) => setProjectId(e.target.value === '' ? null : Number(e.target.value))}
          >
            <option value="">Tüm API'ler</option>
            {projects.map((p) => (
              <option key={p.id} value={p.id}>{p.name}</option>
            ))}
          </select>
        </div>
        <div className="form-field">
          <span className="form-label" id="dashboardPeriod">Dönem</span>
          <div className="btn-group" role="group" aria-labelledby="dashboardPeriod">
            {PERIODS.map((p) => (
              <button
                key={p}
                type="button"
                className={`btn ${days === p ? 'btn-primary' : 'btn-outline-primary'}`}
                aria-pressed={days === p}
                onClick={() => setDays(p)}
              >
                Son {p} gün
              </button>
            ))}
          </div>
        </div>
        <button
          type="button"
          className="btn btn-text-primary inline-flex items-center gap-2"
          onClick={() => setReloadCount((c) => c + 1)}
          disabled={loading}
        >
          <RefreshCw size={16} /> Yenile
        </button>
      </div>

      {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

      {data === null ? (
        !error && <p className="text-muted">Yükleniyor…</p>
      ) : (
        // Yeniden yüklenirken eski görünüm soluk kalır: boş iskelet ya da sayfa zıplaması yok.
        <div className={`transition-opacity ${loading ? 'opacity-60' : ''}`} aria-busy={loading}>
          <KpiRow data={data} />

          <div className="mt-6 grid gap-6 xl:grid-cols-3">
            <Card title="Testlerin durumu" subtitle={`${data.tests.total} testin dönemdeki son sonucu`}>
              <TestStatusBar tests={data.tests} />
            </Card>
            <Card title="Kalan testler" subtitle="Dönemdeki son sonucu “kaldı” olanlar, en yeni önce" className="xl:col-span-2">
              <FailingTests data={data} />
            </Card>
          </div>

          <div className="mt-6 grid gap-6 xl:grid-cols-2">
            <Card title="Günlük çalıştırmalar" subtitle="Test, senaryo ve test seti çalıştırmaları">
              <DailyRunsChart daily={data.daily} />
            </Card>
            <Card title="Yanıt süreleri" subtitle="Hedef API'lerin test isteklerine yanıt süresi, milisaniye (ms)">
              <ResponseTimeChart daily={data.daily} />
            </Card>
          </div>

          <div className="mt-6 grid gap-6 xl:grid-cols-2">
            <Card title="Uygulama sağlığı" subtitle="API başına dönemdeki başarı oranı">
              <ProjectHealthList projects={data.projects} />
            </Card>
            <Card title="Son çalıştırmalar">
              <RecentRuns data={data} />
            </Card>
          </div>
        </div>
      )}
    </>
  )
}

function Card({ title, subtitle, className, children }: {
  title: string
  subtitle?: string
  className?: string
  children: ReactNode
}) {
  return (
    <section className={`card border-0 ${className ?? ''}`}>
      <div className="card-body p-5">
        <h2 className="card-title text-lg">{title}</h2>
        {subtitle && <p className="mb-4 text-sm text-muted">{subtitle}</p>}
        {!subtitle && <div className="mb-4" />}
        {children}
      </div>
    </section>
  )
}

// Üst satırdaki sayı kutucukları. Başarı oranı sayfanın "ana sayısı": tek büyük rakam o.
function KpiRow({ data }: { data: Dashboard }) {
  const s = data.summary
  return (
    <div className="grid gap-6 sm:grid-cols-2 xl:grid-cols-4">
      <StatTile label="Başarı oranı" hero
        value={s.successRate === null ? '—' : percent(s.successRate)}
        note={s.totalRuns === 0 ? 'Bu dönemde çalıştırma yok' : `${s.passedRuns} / ${s.totalRuns} çalıştırma geçti`} />
      <StatTile label="Çalıştırma" value={s.totalRuns.toLocaleString('tr-TR')} note={`Son ${data.days} gün`} />
      <StatTile label="Kalan çalıştırma" value={s.failedRuns.toLocaleString('tr-TR')}
        note={s.failedRuns === 0 ? 'Kalan yok' : `${data.tests.failing} test şu an kalıyor`} />
      <StatTile label="Ortalama yanıt" value={formatMs(s.avgResponseMs)} note={`p95: ${formatMs(s.p95ResponseMs)}`} />
    </div>
  )
}

function StatTile({ label, value, note, hero }: { label: string; value: string; note: string; hero?: boolean }) {
  return (
    <div className="card border-0">
      <div className="card-body p-5">
        <div className="text-sm text-muted">{label}</div>
        <div className={`mt-1 font-semibold ${hero ? 'text-5xl' : 'text-3xl'}`}>{value}</div>
        <div className="mt-1 text-sm text-muted">{note}</div>
      </div>
    </div>
  )
}

function FailingTests({ data }: { data: Dashboard }) {
  if (data.failingTests.length === 0) {
    return (
      <p className="mb-0 flex items-center gap-2 text-muted">
        <CheckCircle2 size={16} className="text-success" aria-hidden />
        {data.tests.passing > 0 ? 'Kalan test yok.' : 'Bu dönemde kalan test yok.'}
      </p>
    )
  }
  const hidden = data.tests.failing - data.failingTests.length
  return (
    <div className="overflow-x-auto">
      <table className="table whitespace-nowrap">
        <thead>
          <tr>
            <th scope="col" className="ps-0">Test</th>
            {data.projectId === null && <th scope="col">API</th>}
            <th scope="col">Ortam</th>
            <th scope="col">Son çalıştırma</th>
          </tr>
        </thead>
        <tbody>
          {data.failingTests.map((t) => (
            <tr key={t.testCaseId}>
              <td className="ps-0">
                <span className="inline-flex items-center gap-2">
                  <XCircle size={16} className="text-danger" aria-label="Kalıyor" />
                  <Link to={`/projects/${t.projectId}`} className="link link-primary link-hover font-medium">{t.name}</Link>
                </span>
              </td>
              {data.projectId === null && <td>{t.projectName}</td>}
              <td>{t.environmentName}</td>
              <td className="text-muted">{dateTime(t.lastRunAt)} · #{t.runId}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {hidden > 0 && <p className="mb-0 text-sm text-muted">… ve {hidden} test daha</p>}
    </div>
  )
}

// Durum eşikleri: %95 ve üstü sağlıklı, %80–95 dikkat, altı kritik. Renk tek başına anlam taşımaz:
// yanında simge ve yüzde yazılı.
function health(project: ProjectHealth): { color: string; label: string; icon: ReactNode } | null {
  if (project.runs === 0) return null
  const rate = project.passed / project.runs
  if (rate >= 0.95) return { color: 'var(--viz-good)', label: 'Sağlıklı', icon: <CheckCircle2 size={14} className="text-success" aria-hidden /> }
  if (rate >= 0.8) return { color: 'var(--viz-warning)', label: 'Dikkat', icon: <AlertTriangle size={14} className="text-warning" aria-hidden /> }
  return { color: 'var(--viz-critical)', label: 'Kritik', icon: <XCircle size={14} className="text-danger" aria-hidden /> }
}

// "Ölçer listesi": her satırda ad, başarı oranı çubuğu ve sayı; çubuklar hizalı.
function ProjectHealthList({ projects }: { projects: ProjectHealth[] }) {
  if (projects.length === 0) return <p className="mb-0 text-muted">Henüz API yok.</p>
  return (
    <ul className="flex list-none flex-col gap-3 ps-0">
      {projects.map((p) => {
        const h = health(p)
        const rate = p.runs === 0 ? 0 : p.passed / p.runs
        return (
          <li key={p.projectId} className="grid items-center gap-x-3 gap-y-1 sm:grid-cols-[10rem_1fr_9rem]">
            <Link to={`/projects/${p.projectId}`} className="link link-primary link-hover truncate font-medium">{p.name}</Link>
            <div className="h-2 rounded-full bg-(--viz-grid)" role="img"
              aria-label={p.runs === 0 ? `${p.name}: çalıştırma yok` : `${p.name}: başarı oranı ${percent(rate)}`}>
              {h && <div className="h-2 rounded-full" style={{ width: `${rate * 100}%`, background: h.color }} />}
            </div>
            <div className="flex items-center gap-1.5 text-sm sm:justify-end">
              {h ? (
                <>
                  {h.icon}
                  <span className="font-semibold tabular-nums">{percent(rate)}</span>
                  <span className="text-muted">{h.label} · {p.runs}</span>
                </>
              ) : (
                <span className="text-muted">Çalıştırma yok</span>
              )}
            </div>
          </li>
        )
      })}
    </ul>
  )
}

function RecentRuns({ data }: { data: Dashboard }) {
  if (data.recentRuns.length === 0) return <p className="mb-0 text-muted">Bu dönemde çalıştırma yok.</p>
  return (
    <ul className="flex list-none flex-col ps-0">
      {data.recentRuns.map((r) => (
        <li key={r.id} className="flex items-center gap-3 border-b border-subtle py-2 last:border-0">
          <span className={`badge ${r.passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}>
            {r.passed ? 'GEÇTİ' : 'KALDI'}
          </span>
          <span className="min-w-0 flex-1 truncate">
            <span className="font-medium">{r.targetName}</span>
            <span className="ms-2 text-sm text-muted">
              {kindLabels[r.kind]}
              {r.kind !== 'TEST' && ` · ${r.passedCount}/${r.totalCount}`}
              {data.projectId === null && r.projectName && ` · ${r.projectName}`} · {r.environmentName}
            </span>
          </span>
          <span className="whitespace-nowrap text-sm text-muted">{dateTime(r.startedAt)}</span>
        </li>
      ))}
    </ul>
  )
}
