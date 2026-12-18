import { ChevronDown, ChevronRight, Download, RefreshCw, RotateCcw } from 'lucide-react'
import { Fragment, useEffect, useRef, useState, type KeyboardEvent } from 'react'
import { useSearchParams } from 'react-router'
import { errorMessage } from '../api/client'
import { listProjects, type Project } from '../api/projects'
import { cancelRun, getRun, junitUrl, listRuns, missingResultMessage, rerunRun, type RunDetail, type RunKind, type RunPage, type RunSummary } from '../api/runs'
import RunSnapshotView from '../components/RunSnapshotView'
import ScenarioRunResult from '../components/ScenarioRunResult'
import StepProject from '../components/StepProject'
import SuiteRunResult from '../components/SuiteRunResult'
import TestRunResult from '../components/TestRunResult'
import { useSession } from '../session/useSession'

// Geçmiş türlere göre ayrı sekmelerde: senaryolar ve test setleri farklı şeyler (zincirli akış / bağımsız testler),
// aynı listede karışınca okunmuyor. key adreste görünür: /runs?tur=test-seti. Böylece sayfa yenilenince sekme kalır.
const tabs: { key: string; kind: RunKind; label: string; empty: string }[] = [
  { key: 'senaryo', kind: 'SCENARIO', label: 'Senaryo geçmişi', empty: 'Henüz senaryo çalıştırılmadı.' },
  { key: 'test-seti', kind: 'SUITE', label: 'Test seti geçmişi', empty: 'Henüz test seti çalıştırılmadı.' },
  { key: 'test', kind: 'TEST', label: 'Tekil testler', empty: "Henüz tek başına test çalıştırılmadı (API sayfasındaki Testler sekmesi)." },
]

// "/runs": çalıştırma geçmişi. Her sekmede tek tür; kayıtlar en yeni üstte olacak şekilde sıralı.
// Proje filtresi seçilirse yalnızca o projeye dokunan çalıştırmalar (çok projeli senaryolar dahil) görünür.
// Bir satırın herhangi bir yerine tıklanınca o çalıştırmanın sonucu, çalıştırma anındaki görünümüyle, satırın hemen
// altında açılır; tekrar tıklanınca kapanır.
export default function RunHistoryPage() {
  // Proje filtresi adreste: /runs?projectId=3. Böylece başka sayfadan "bu projenin geçmişi"ne link verilebilir
  // ve sayfa yenilenince filtre kaybolmaz. useSearchParams: adresin "?..." kısmını okur/yazar.
  const [searchParams, setSearchParams] = useSearchParams()
  const projectIdParam = searchParams.get('projectId')
  const projectId = projectIdParam === null ? null : Number(projectIdParam)
  // Adreste geçersiz ya da hiç sekme yoksa ilk sekme (senaryo).
  const tab = tabs.find((t) => t.key === searchParams.get('tur')) ?? tabs[0]
  const kind = tab.kind
  const [projects, setProjects] = useState<Project[]>([])
  const [page, setPage] = useState(0)
  const [data, setData] = useState<RunPage | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)
  const [detail, setDetail] = useState<RunDetail | null>(null)
  // Yeniden çalıştırma isteği gönderiliyor; çift tıklamayla iki çalıştırma başlamasın.
  const [rerunning, setRerunning] = useState(false)
  // Manuel "Yenile" düğmesi için: arttıkça liste tekrar yüklenir.
  const [reloadCount, setReloadCount] = useState(0)
  // Tablo kaydırma kutusunun görünen genişliği. Ayrıntı satırı tablonun içinde ama tablo ekrandan genişse
  // ayrıntı da onunla genişlemesin diye bu genişliğe sabitlenir (yoksa sonucu okumak için yana kaydırmak gerekirdi).
  const scrollBox = useRef<HTMLDivElement>(null)
  const [boxWidth, setBoxWidth] = useState<number | null>(null)

  useEffect(() => {
    const box = scrollBox.current
    if (!box) return
    // ResizeObserver: öğenin boyutu değişince (pencere daralınca, menü açılınca) haber verir.
    const observer = new ResizeObserver(() => setBoxWidth(box.clientWidth))
    observer.observe(box)
    return () => observer.disconnect()
  }, [data])

  // Proje/tür filtresi, sayfa ya da "Yenile" değişince listeyi yükle.
  useEffect(() => {
    // ignore: istek sürerken filtre değişirse eski (geç gelen) yanıt yenisinin üzerine yazılmasın.
    let ignore = false
    setLoading(true)
    listRuns(projectId, page, kind)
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
    // useEffect'in döndürdüğü fonksiyon "temizlik": bir sonraki çalıştırmadan önce çağrılır.
    return () => {
      ignore = true
    }
  }, [projectId, page, kind, reloadCount])

  // Süren (RUNNING) bir çalıştırma görünüyorsa liste 2 sn'de bir kendiliğinden yenilenir: ilerleme ve
  // bitiş, "Yenile"ye basmadan görünür. Süren yoksa zamanlayıcı kurulmaz (boşuna istek atılmaz).
  const hasRunning = data?.items.some((r) => r.status === 'RUNNING') ?? false
  useEffect(() => {
    if (!hasRunning) return
    const timer = setTimeout(() => setReloadCount((c) => c + 1), 2000)
    return () => clearTimeout(timer)
  }, [hasRunning, data])

  // Açık ayrıntı süren bir çalıştırmanınsa ve liste onun bittiğini gösteriyorsa, sonucunu yükle.
  useEffect(() => {
    if (detail?.summary.status !== 'RUNNING' || !data) return
    const fresh = data.items.find((r) => r.id === detail.summary.id)
    if (!fresh || fresh.status === 'RUNNING') return
    getRun(fresh.id).then(setDetail).catch(() => {})
  }, [data, detail])

  useEffect(() => {
    listProjects()
      .then(setProjects)
      .catch(() => {}) // filtre listesi olmadan da geçmiş görünür
  }, [])

  const projectNameById = new Map(projects.map((p) => [p.id, p.name]))

  // Adresteki filtreleri birlikte yazar; birini değiştirirken diğeri kaybolmasın.
  function updateParams(nextTab: string, nextProjectId: number | null) {
    const params: Record<string, string> = { tur: nextTab }
    if (nextProjectId !== null) params.projectId = String(nextProjectId)
    setSearchParams(params)
    setPage(0)
    setDetail(null)
  }

  function changeTab(next: string) {
    updateParams(next, projectId)
  }

  function changeProject(next: number | null) {
    updateParams(tab.key, next)
  }

  async function openDetail(id: number) {
    if (detail?.summary.id === id) {
      setDetail(null)
      return
    }
    try {
      setDetail(await getRun(id))
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  // Satırdaki "İptal": çalıştırma hemen durmaz, sürmekte olan istek bitince kalan adımlar atlanır.
  async function cancel(id: number) {
    try {
      const summary = await cancelRun(id)
      // Satır hemen "iptal ediliyor" görünsün; asıl bitiş otomatik yenilemeyle gelir.
      setData((prev) => prev && { ...prev, items: prev.items.map((r) => (r.id === id ? summary : r)) })
      setError(null)
    } catch (e) {
      // 409: bu arada bitmiş olabilir; liste yenilenince doğru hali görünür.
      setError(errorMessage(e))
      setReloadCount((c) => c + 1)
    }
  }

  // "Yeniden çalıştır": yeni bir kayıt oluşur, asıl kayıt değişmez. Yeni kayıt listenin başında ve açık gelir;
  // sürdüğü için liste kendiliğinden yenilenir, bitince sonucu yüklenir (yukarıdaki iki useEffect).
  async function rerun(id: number, onlyFailed: boolean) {
    setRerunning(true)
    try {
      const started = await rerunRun(id, onlyFailed)
      setDetail(await getRun(started.runId))
      setPage(0)
      setReloadCount((c) => c + 1)
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setRerunning(false)
    }
  }

  return (
    <>
      <h1 className="mb-1 text-2xl font-bold">Çalıştırma geçmişi</h1>
      <p className="text-muted">Elle, zamanlanmış olarak ya da CI'dan başlatılan çalıştırmalar; en yeni üstte.</p>

      {/* Sekmeler: role="tablist" ekran okuyucuya bunun bir sekme grubu olduğunu söyler. */}
      <div className="nav nav-underline mt-6 border-b border-subtle" role="tablist" aria-label="Geçmiş türü">
        {tabs.map((t) => (
          <button
            key={t.key}
            type="button"
            role="tab"
            aria-selected={t.key === tab.key}
            className={`nav-link px-4 py-2 ${t.key === tab.key ? 'active font-semibold' : 'text-muted'}`}
            onClick={() => changeTab(t.key)}
          >
            {t.label}
          </button>
        ))}
      </div>
      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <h2 className="card-title text-lg">{tab.label}</h2>
            <div className="flex items-center gap-2">
              <select
                aria-label="API"
                className="form-select form-select-sm w-auto"
                value={projectId ?? ''}
                onChange={(e) => changeProject(e.target.value === '' ? null : Number(e.target.value))}
              >
                <option value="">Tüm API'ler</option>
                {projects.map((p) => (
                  <option key={p.id} value={p.id}>{p.name}</option>
                ))}
              </select>
              <button
                type="button"
                className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1"
                onClick={() => setReloadCount((c) => c + 1)}
                disabled={loading}
              >
                <RefreshCw size={14} /> Yenile
              </button>
            </div>
          </div>

          {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

          {data === null ? (
            <p className="mb-0 text-muted">Yükleniyor…</p>
          ) : data.items.length === 0 ? (
            <p className="mb-0 text-muted">
              {projectId === null ? tab.empty : 'Bu API için bu türde çalıştırma yok.'}
            </p>
          ) : (
            <>
              <div ref={scrollBox} className="overflow-x-auto">
                <table className="table whitespace-nowrap">
                  <thead>
                    <tr>
                      <th scope="col" className="ps-0" aria-sort="descending">Zaman ↓</th>
                      <th scope="col">Ad</th>
                      <th scope="col">API</th>
                      <th scope="col">Ortam</th>
                      <th scope="col">Sonuç</th>
                      <th scope="col" className="text-end">Süre</th>
                      <th scope="col"></th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.items.map((run) => {
                      const open = detail?.summary.id === run.id
                      // Klavyeyle de açılabilsin: satıra Tab ile gelinip Enter ya da boşlukla açılır.
                      const onKey = (e: KeyboardEvent) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault()
                          void openDetail(run.id)
                        }
                      }
                      return (
                        <Fragment key={run.id}>
                          <tr
                            className={`cursor-pointer hover:bg-subtle ${open ? 'table-active' : ''}`}
                            onClick={() => void openDetail(run.id)}
                            onKeyDown={onKey}
                            tabIndex={0}
                            aria-expanded={open}
                            title={open ? 'Ayrıntıyı kapat' : 'Ayrıntıyı göster'}
                          >
                            <td className="ps-0 text-muted">{new Date(run.startedAt).toLocaleString('tr-TR')}</td>
                            <td className="font-semibold">
                              {run.targetName}
                              {run.trigger === 'SCHEDULE' && (
                                <span className="badge badge-subtle-info ms-2 font-normal" title="Zamanlayıcı başlattı">zamanlanmış</span>
                              )}
                              {run.trigger === 'CI' && (
                                <span className="badge badge-subtle-info ms-2 font-normal" title="Bir CI işi (pipeline) başlattı">CI</span>
                              )}
                              {run.rerunOf !== null && (
                                <span className="badge badge-subtle-neutral ms-2 font-normal"
                                  title={run.partial ? `#${run.rerunOf} çalıştırmasındaki testlerin yalnızca bir kısmı yeniden çalıştı` : `#${run.rerunOf} yeniden çalıştırıldı`}>
                                  {run.partial ? 'kalanlar' : 'tekrar'} · #{run.rerunOf}
                                </span>
                              )}
                            </td>
                            <td>
                              <div className="flex flex-wrap gap-1">
                                {run.projectIds.map((id) => <StepProject key={id} name={projectNameById.get(id) ?? `#${id}`} />)}
                              </div>
                            </td>
                            <td className="max-w-xs truncate" title={run.environmentName}>{run.environmentName}</td>
                            <td>
                              <RunStatusCell run={run} onCancel={() => void cancel(run.id)} />
                            </td>
                            <td className="text-end text-muted">{run.status === 'RUNNING' ? 'sürüyor' : `${run.durationMs} ms`}</td>
                            <td className="pe-0 text-end text-muted">
                              {open ? <ChevronDown size={16} aria-hidden /> : <ChevronRight size={16} aria-hidden />}
                            </td>
                          </tr>
                          {open && detail && (
                            // Ayrıntı tıklanan satırın hemen altında: kullanıcı sonucu tıkladığı yerde görür.
                            <tr>
                              <td colSpan={7} className="p-0">
                                {/* sticky left-0: tablo yana kaydırılsa bile ayrıntı görünen alanda kalır. */}
                                <div className="sticky left-0 whitespace-normal pb-4"
                                  style={boxWidth === null ? undefined : { width: boxWidth }}>
                                  {run.status !== 'RUNNING' && detail.summary.status !== 'RUNNING' && (
                                    <RunActions run={detail.summary} busy={rerunning}
                                      onRerun={(onlyFailed) => void rerun(run.id, onlyFailed)} />
                                  )}
                                  <RunDetailView detail={detail} />
                                </div>
                              </td>
                            </tr>
                          )}
                        </Fragment>
                      )
                    })}
                  </tbody>
                </table>
              </div>

              {data.totalPages > 1 && (
                <div className="mt-3 flex items-center justify-end gap-3 text-sm">
                  <span className="text-muted">
                    Sayfa {data.page + 1}/{data.totalPages} · {data.totalElements} kayıt
                  </span>
                  <button className="btn btn-outline-neutral btn-sm" disabled={page === 0 || loading}
                          onClick={() => setPage(page - 1)}>
                    Daha yeni
                  </button>
                  <button className="btn btn-outline-neutral btn-sm" disabled={page + 1 >= data.totalPages || loading}
                          onClick={() => setPage(page + 1)}>
                    Daha eski
                  </button>
                </div>
              )}
            </>
          )}

        </div>
      </div>
    </>
  )
}

// Sonuç hücresi. Faz 6a'dan beri çalıştırmanın bir durumu var: sürüyor, bitti (geçti/kaldı), iptal edildi
// ya da yarıda kaldı (uygulama kapandı). Geçti/kaldı yalnızca bitmiş ve iptal edilmiş çalıştırmada anlamlı.
function RunStatusCell({ run, onCancel }: { run: RunSummary; onCancel: () => void }) {
  const { canAll } = useSession()
  const counts = run.kind !== 'TEST' && <span className="ms-2 text-sm text-muted">{run.passedCount}/{run.totalCount}</span>
  if (run.status === 'RUNNING') {
    const p = run.progress
    return (
      <span className="inline-flex items-center gap-2">
        <span className="badge badge-subtle-info">SÜRÜYOR</span>
        <span className="text-sm text-muted">
          {p?.cancelRequested ? 'İptal ediliyor…' : p ? `${p.done}/${p.total} ${p.unit}` : ''}
        </span>
        {/* stopPropagation: tıklama satıra geçip ayrıntıyı açmasın. */}
        {canAll('RUN', run.projectIds) && <button type="button" className="btn btn-outline-danger btn-sm" disabled={!!p?.cancelRequested}
          onClick={(e) => { e.stopPropagation(); onCancel() }} onKeyDown={(e) => e.stopPropagation()}>
          İptal
        </button>}
      </span>
    )
  }
  if (run.status === 'CANCELLED') {
    return <><span className="badge badge-subtle-warning" title="Kullanıcı iptal etti; kalan adımlar çalıştırılmadı">İPTAL EDİLDİ</span>{counts}</>
  }
  if (run.status === 'INTERRUPTED') {
    return <span className="badge badge-subtle-neutral" title="Uygulama kapandığı ya da beklenmeyen bir hata olduğu için yarıda kaldı">YARIDA KALDI</span>
  }
  return (
    <>
      <span className={`badge ${run.passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}>{run.passed ? 'GEÇTİ' : 'KALDI'}</span>
      {counts}
    </>
  )
}

// Biten çalıştırmayla yapılabilecekler (Faz 6b): yeniden çalıştırmak ve JUnit raporunu indirmek.
function RunActions({ run, busy, onRerun }: { run: RunSummary; busy: boolean; onRerun: (onlyFailed: boolean) => void }) {
  const canRun = useSession().canAll('RUN', run.projectIds)
  // Yalnızca test setinde: testler bağımsız. Senaryoda adımlar birbirine bağlı, ortasından başlanamaz.
  const failed = run.kind === 'SUITE' ? run.totalCount - run.passedCount : 0
  return (
    <div className="mt-3 flex flex-wrap items-center gap-2 px-1">
      <span className="me-auto text-sm text-muted">Çalıştırma #{run.id}</span>
      {canRun && failed > 0 && (
        <button type="button" className="btn btn-primary btn-sm inline-flex items-center gap-1" disabled={busy}
          onClick={() => onRerun(true)} title="Geçmeyen testleri, aynı ortam ve değişkenlerle yeniden çalıştırır">
          <RotateCcw size={14} aria-hidden /> Kalanları çalıştır ({failed})
        </button>
      )}
      {canRun && <button type="button" className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1" disabled={busy}
        onClick={() => onRerun(false)} title="Aynı ortam ve değişkenlerle, testlerin güncel haliyle baştan çalıştırır">
        <RotateCcw size={14} aria-hidden /> Yeniden çalıştır
      </button>}
      <a className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1" href={junitUrl(run.id)} download
        title="CI araçlarının okuduğu test raporu biçimi">
        <Download size={14} aria-hidden /> JUnit XML
      </a>
    </div>
  )
}

// Açılan kaydın iki görünümü: çalıştırmanın sonucu ve çalıştırmada kullanılan tanımlar (anlık görüntü, Faz 5a).
// Tanım yalnızca sekmesi açılınca yüklenir; çoğu zaman sonuca bakmak yeter, kopyası da büyük olabilir.
// Satır kapanıp başka bir satır açılınca bu bileşen yeniden kurulur; sekme yine "Sonuç"tan başlar.
function RunDetailView({ detail }: { detail: RunDetail }) {
  const [view, setView] = useState<'result' | 'snapshot'>('result')
  const views = [
    { key: 'result', label: 'Sonuç' },
    { key: 'snapshot', label: 'Çalıştırılan tanım' },
  ] as const
  return (
    <div className="px-1">
      <div className="nav nav-underline mt-2 border-b border-subtle" role="tablist" aria-label="Ayrıntı görünümü">
        {views.map((v) => (
          <button
            key={v.key}
            type="button"
            role="tab"
            aria-selected={view === v.key}
            className={`nav-link px-3 py-1.5 text-sm ${view === v.key ? 'active font-semibold' : 'text-muted'}`}
            onClick={() => setView(v.key)}
          >
            {v.label}
          </button>
        ))}
      </div>
      {view === 'result' ? (
        <RunResultView detail={detail} />
      ) : (
        <RunSnapshotView runId={detail.summary.id} kind={detail.kind} />
      )}
    </div>
  )
}

// Açılan kaydın sonucu; türüne göre test, senaryo ya da test seti görünümü.
// key: başka bir kayıt açılınca sonuç bileşeni sıfırdan kurulsun (açık adım/test seçimi taşınmasın).
function RunResultView({ detail }: { detail: RunDetail }) {
  // Sürüyorsa ya da yarıda kaldıysa sonuç yok.
  if (detail.result === null) return <p className="mt-3 text-muted">{missingResultMessage(detail.summary)}</p>
  if (detail.kind === 'TEST') {
    return (
      <TestRunResult
        key={detail.summary.id}
        result={detail.result}
        projectId={detail.result.projectId ?? detail.summary.projectIds[0]}
        runId={detail.summary.id}
      />
    )
  }
  if (detail.kind === 'SCENARIO') {
    return <ScenarioRunResult key={detail.summary.id} result={detail.result} fallbackProjectId={singleProject(detail)} />
  }
  return <SuiteRunResult key={detail.summary.id} result={detail.result} fallbackProjectId={singleProject(detail)} />
}

// Eski (tek projeli) kayıtlarda adımların projesi yazılı değil; kayıt tek projeye aitse o proje kullanılır.
function singleProject(detail: RunDetail): number | undefined {
  return detail.summary.projectIds.length === 1 ? detail.summary.projectIds[0] : undefined
}
