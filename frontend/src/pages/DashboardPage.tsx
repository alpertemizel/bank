import { CalendarClock, Play, RefreshCw, Square, X } from 'lucide-react'
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../api/client'
import { getDashboard, type Dashboard, type TargetStatus } from '../api/dashboard'
import { listScenarios, type Scenario } from '../api/scenarios'
import { listSchedules, type Schedule } from '../api/schedules'
import { listTestSuites, type TestSuite } from '../api/testSuites'
import SuccessTrendChart from '../components/charts/SuccessTrendChart'
import { percent } from '../components/charts/chartUtils'
import TargetTable from '../components/dashboard/TargetTable'
import { targetKey, useBatchRun, type BatchSummary } from '../components/dashboard/useBatchRun'
import { useWorkspace } from '../components/useWorkspace'

const PERIODS = [7, 30, 90] as const
// Ortam seçiminde önce bilinen sıra, sonra diğerleri alfabetik.
const ENVIRONMENT_ORDER = ['DEV', 'TEST', 'UAT']
// Seçilen ortam tarayıcıda hatırlanır: kullanıcı her girişte yeniden seçmesin.
const ENVIRONMENT_KEY = 'dashboard.environment'

function formatMs(value: number | null): string {
  return value === null ? '—' : `${value.toLocaleString('tr-TR')} ms`
}

function dateTime(iso: string): string {
  return new Date(iso).toLocaleString('tr-TR', { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })
}

// Dashboard ("/dashboard"). Yukarıdan aşağı üç soruya cevap verir:
//   1. Durum: kutucuklar, önceki dönemle karşılaştırmalı (▲/▼).
//   2. Eylem + ayrıntı: senaryolar ve test setleri tablosu. "Tümünü çalıştır" hepsini sırayla çalıştırır,
//      sonuçlar tablonun satırlarında canlı görünür; her satır tek başına da çalıştırılabilir.
//   3. Gidişat: başarı trendi ve yaklaşan zamanlamalar.
// Üstteki filtreler (API, dönem) sayfadaki her şeyi birlikte değiştirir.
export default function DashboardPage() {
  const workspace = useWorkspace()
  const [projectId, setProjectId] = useState<number | null>(null)
  const [days, setDays] = useState<number>(7)
  const [data, setData] = useState<Dashboard | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [reloadCount, setReloadCount] = useState(0)
  const [scenarios, setScenarios] = useState<Scenario[]>([])
  const [suites, setSuites] = useState<TestSuite[]>([])
  const [schedules, setSchedules] = useState<Schedule[]>([])
  const [environment, setEnvironment] = useState<string>(() => localStorage.getItem(ENVIRONMENT_KEY) ?? '')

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

  // Çalıştırmak için senaryo/set tanımları (hangi API'ler, hangi değişkenler) ve zamanlamalar.
  useEffect(() => {
    Promise.all([listScenarios(), listTestSuites(), listSchedules()])
      .then(([sc, su, sh]) => {
        setScenarios(sc)
        setSuites(su)
        setSchedules(sh)
      })
      .catch((e) => setError(errorMessage(e)))
  }, [reloadCount])

  // Tüm API'lerdeki ortam adları (DEV, TEST, UAT...), tekrarsız.
  const environmentNames = useMemo(() => {
    const names = new Set(Object.values(workspace.environmentsByProject).flat().map((e) => e.name.toUpperCase()))
    return [...names].sort((a, b) => {
      const ia = ENVIRONMENT_ORDER.indexOf(a)
      const ib = ENVIRONMENT_ORDER.indexOf(b)
      if (ia !== -1 || ib !== -1) return (ia === -1 ? 99 : ia) - (ib === -1 ? 99 : ib)
      return a.localeCompare(b, 'tr')
    })
  }, [workspace.environmentsByProject])
  // Kayıtlı seçim artık yoksa ilk ortam.
  const selectedEnvironment = environmentNames.includes(environment) ? environment : (environmentNames[0] ?? '')

  const reload = useCallback(() => setReloadCount((c) => c + 1), [])
  const defs = useMemo(
    () => ({ scenarios, suites, environmentsByProject: workspace.environmentsByProject }),
    [scenarios, suites, workspace.environmentsByProject],
  )
  const batch = useBatchRun(defs, reload)
  // Tablodaki her satırın API'leri, senaryo/set tanımlarından ("SCENARIO:12" → [PayHub, Auth]).
  const apis = useMemo(() => Object.fromEntries([
    ...scenarios.map((s) => [targetKey({ kind: 'SCENARIO', id: s.id }), s.projects]),
    ...suites.map((s) => [targetKey({ kind: 'SUITE', id: s.id }), s.projects]),
  ]), [scenarios, suites])

  function chooseEnvironment(name: string) {
    setEnvironment(name)
    localStorage.setItem(ENVIRONMENT_KEY, name)
  }

  function runAll() {
    if (data) void batch.run(data.targets, selectedEnvironment)
  }

  function runOne(target: TargetStatus) {
    void batch.run([target], selectedEnvironment)
  }

  const noEnvironment = !workspace.loading && environmentNames.length === 0

  return (
    <>
      <div className="mb-5 flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="mb-1 text-2xl font-bold">Dashboard</h1>
          <p className="mb-0 text-muted">Senaryoların ve test setlerinin durumu; hepsini buradan çalıştırabilirsiniz.</p>
        </div>
        {/* Sayfanın ana eylemi: sağ üstte, tek birincil düğme. */}
        <div className="flex items-end gap-2">
          <div className="form-field">
            <label htmlFor="dashboardEnvironment" className="form-label">Ortam</label>
            <select id="dashboardEnvironment" className="form-select" value={selectedEnvironment}
              onChange={(e) => chooseEnvironment(e.target.value)} disabled={batch.running || noEnvironment}>
              {noEnvironment && <option value="">Ortam yok</option>}
              {environmentNames.map((name) => <option key={name} value={name}>{name}</option>)}
            </select>
          </div>
          {batch.running ? (
            <button type="button" className="btn btn-outline-danger inline-flex items-center gap-2" onClick={batch.stop}>
              <Square size={16} aria-hidden /> Durdur
            </button>
          ) : (
            <button type="button" className="btn btn-primary inline-flex items-center gap-2" onClick={runAll}
              disabled={!data || data.targets.length === 0 || noEnvironment || workspace.loading}>
              <Play size={16} aria-hidden /> Tümünü çalıştır
            </button>
          )}
        </div>
      </div>

      {batch.summary && <BatchBanner summary={batch.summary} running={batch.running} environment={selectedEnvironment} onClose={batch.clear} />}

      <div className="mb-5 flex flex-wrap items-end gap-3">
        <div className="form-field w-full sm:w-56">
          <label htmlFor="dashboardProject" className="form-label">API</label>
          <select id="dashboardProject" className="form-select" value={projectId ?? ''}
            onChange={(e) => setProjectId(e.target.value === '' ? null : Number(e.target.value))}>
            <option value="">Tüm API'ler</option>
            {workspace.projects.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
          </select>
        </div>
        <div className="form-field">
          <span className="form-label" id="dashboardPeriod">Dönem</span>
          <div className="btn-group" role="group" aria-labelledby="dashboardPeriod">
            {PERIODS.map((p) => (
              <button key={p} type="button" className={`btn ${days === p ? 'btn-primary' : 'btn-outline-primary'}`}
                aria-pressed={days === p} onClick={() => setDays(p)}>
                Son {p} gün
              </button>
            ))}
          </div>
        </div>
        <button type="button" className="btn btn-text-primary inline-flex items-center gap-2" onClick={reload}
          disabled={loading}>
          <RefreshCw size={16} /> Yenile
        </button>
      </div>

      {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

      {data === null ? (
        !error && <p className="text-muted">Yükleniyor…</p>
      ) : (
        // Yeniden yüklenirken eski görünüm soluk kalır: boş iskelet ya da sayfa zıplaması yok.
        <div className={`flex flex-col gap-6 transition-opacity ${loading ? 'opacity-60' : ''}`} aria-busy={loading}>
          <KpiRow data={data} />

          <Card title="Senaryolar ve test setleri" subtitle={`Önce kalanlar. Başarı oranı son ${data.days} günün çalıştırmalarından.`}>
            <TargetTable targets={data.targets} apis={apis} live={batch.live} busy={batch.running || noEnvironment} onRun={runOne} />
          </Card>

          <div className="grid gap-6 xl:grid-cols-3">
            <Card title="Başarı trendi" subtitle="Her gün çalıştırmaların yüzde kaçı geçti" className="xl:col-span-2">
              <SuccessTrendChart daily={data.daily} />
            </Card>
            <Card title="Yaklaşan zamanlamalar">
              <UpcomingSchedules schedules={schedules} />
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

// Toplu çalıştırmanın ilerlemesi: çalışırken ilerleme çubuğu ve Durdur, bitince özet.
function BatchBanner({ summary, running, environment, onClose }: {
  summary: BatchSummary
  running: boolean
  environment: string
  onClose: () => void
}) {
  const ratio = summary.total === 0 ? 0 : summary.finished / summary.total
  const counts = `${summary.passed} geçti · ${summary.failed} kaldı · ${summary.skipped} atlandı`
  return (
    <div className={`alert mb-5 ${running ? 'alert-subtle-info' : summary.failed > 0 ? 'alert-subtle-danger' : 'alert-subtle-success'}`}
      role="status">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <span>
          <span className="font-semibold">
            {running ? `Çalışıyor (${environment}): ${summary.finished}/${summary.total}` : `Çalıştırma bitti (${environment})`}
          </span>
          <span className="ms-2">{counts}</span>
        </span>
        {!running && (
          <button type="button" className="btn btn-icon btn-sm" onClick={onClose} aria-label="Özeti kapat">
            <X size={16} />
          </button>
        )}
      </div>
      {running && (
        <div className="mt-2 h-1.5 rounded-full bg-(--viz-grid)" role="progressbar" aria-valuemin={0}
          aria-valuemax={summary.total} aria-valuenow={summary.finished}>
          <div className="h-1.5 rounded-full bg-(--viz-series-1) transition-all" style={{ width: `${ratio * 100}%` }} />
        </div>
      )}
    </div>
  )
}

// Önceki döneme göre değişim. better: artış iyi mi (başarı oranı) kötü mü (kalan test, yanıt süresi)?
// neutral: yönün iyi/kötü anlamı yok (çalıştırma sayısı).
type Delta = { text: string; tone: 'good' | 'bad' | 'neutral' } | null

function delta(current: number | null, previous: number | null, better: 'up' | 'down' | 'neutral',
               format: (n: number) => string): Delta {
  if (current === null || previous === null) return null
  const diff = current - previous
  if (Math.abs(diff) < 1e-9) return { text: '= değişmedi', tone: 'neutral' }
  const arrow = diff > 0 ? '▲' : '▼'
  const tone = better === 'neutral' ? 'neutral' : (diff > 0) === (better === 'up') ? 'good' : 'bad'
  return { text: `${arrow} ${format(Math.abs(diff))}`, tone }
}

// Üst satırdaki sayı kutucukları; her birinde önceki aynı uzunluktaki dönemle karşılaştırma.
function KpiRow({ data }: { data: Dashboard }) {
  const s = data.summary
  const p = data.previous
  const hadPrevious = p.totalRuns > 0
  const vs = `önceki ${data.days} güne göre`
  return (
    <div className="grid gap-6 sm:grid-cols-2 xl:grid-cols-4">
      <StatTile label="Başarı oranı"
        value={s.successRate === null ? '—' : percent(s.successRate)}
        note={s.totalRuns === 0 ? 'Bu dönemde çalıştırma yok' : `${s.passedRuns}/${s.totalRuns} çalıştırma geçti`}
        delta={hadPrevious ? delta(s.successRate, p.successRate, 'up', (n) => `${Math.round(n * 100)} puan`) : null}
        vs={vs} />
      <StatTile label="Şu an kalan test" value={data.tests.failing.toLocaleString('tr-TR')}
        note={`${data.tests.total} testin son sonucuna göre`}
        delta={hadPrevious ? delta(data.tests.failing, p.failingTests, 'down', String) : null} vs={vs} />
      <StatTile label="Çalıştırma" value={s.totalRuns.toLocaleString('tr-TR')} note={`Son ${data.days} gün`}
        delta={hadPrevious ? delta(s.totalRuns, p.totalRuns, 'neutral', String) : null} vs={vs} />
      <StatTile label="Yanıt süresi (p95)" value={formatMs(s.p95ResponseMs)}
        note={`İsteklerin %95'i bunun altında · ort. ${formatMs(s.avgResponseMs)}`}
        delta={hadPrevious ? delta(s.p95ResponseMs, p.p95ResponseMs, 'down', (n) => `${Math.round(n)} ms`) : null}
        vs={vs} />
    </div>
  )
}

function StatTile({ label, value, note, delta, vs }: { label: string; value: string; note: string; delta: Delta; vs: string }) {
  const toneClass = delta?.tone === 'good' ? 'text-success' : delta?.tone === 'bad' ? 'text-danger' : 'text-muted'
  return (
    <div className="card border-0">
      <div className="card-body p-5">
        <div className="text-sm text-muted">{label}</div>
        <div className="mt-1 flex items-baseline gap-2">
          <span className="text-3xl font-semibold">{value}</span>
          {delta && <span className={`text-sm font-medium ${toneClass}`} title={vs}>{delta.text}</span>}
        </div>
        <div className="mt-1 text-sm text-muted">{note}</div>
      </div>
    </div>
  )
}

const scheduleStatus = {
  PASSED: { label: 'geçti', className: 'text-success' },
  FAILED: { label: 'kaldı', className: 'text-danger' },
  ERROR: { label: 'hata', className: 'text-danger' },
} as const

function UpcomingSchedules({ schedules }: { schedules: Schedule[] }) {
  const upcoming = schedules
    .filter((s) => s.enabled && s.nextRunAt !== null)
    .sort((a, b) => a.nextRunAt!.localeCompare(b.nextRunAt!))
    .slice(0, 5)
  if (upcoming.length === 0) {
    return (
      <p className="mb-0 text-muted">
        Açık zamanlama yok. <Link to="/schedules" className="link link-primary">Zamanlama ekle →</Link>
      </p>
    )
  }
  return (
    <ul className="flex list-none flex-col ps-0">
      {upcoming.map((s) => (
        <li key={s.id} className="flex items-start gap-3 border-b border-subtle py-2 last:border-0">
          <CalendarClock size={18} className="mt-0.5 shrink-0 text-muted" aria-hidden />
          <div className="min-w-0 flex-1">
            <div className="truncate font-medium">{s.name}</div>
            <div className="truncate text-sm text-muted">{s.scenarioName ?? s.suiteName}</div>
          </div>
          <div className="text-end text-sm whitespace-nowrap">
            <div>{dateTime(s.nextRunAt!)}</div>
            {s.lastStatus && (
              <div className={scheduleStatus[s.lastStatus].className}>son: {scheduleStatus[s.lastStatus].label}</div>
            )}
          </div>
        </li>
      ))}
      <li className="pt-2"><Link to="/schedules" className="link link-primary text-sm">Tüm zamanlamalar →</Link></li>
    </ul>
  )
}
