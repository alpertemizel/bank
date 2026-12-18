import { ChevronDown, ChevronRight, Clock, Loader2, Play } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { errorMessage } from '../../api/client'
import type { TargetStatus } from '../../api/dashboard'
import type { ProjectRef } from '../../api/projects'
import { getRun, missingResultMessage, type RunDetail } from '../../api/runs'
import ScenarioRunResult from '../ScenarioRunResult'
import SuiteRunResult from '../SuiteRunResult'
import { percent } from '../charts/chartUtils'
import { targetKey, type LiveState } from './useBatchRun'

const kindLabels = { SCENARIO: 'Senaryo', SUITE: 'Test seti' } as const
// Çalıştırma geçmişi sayfasındaki sekmelerin adres karşılığı (/runs?tur=...).
const historyTabs = { SCENARIO: 'senaryo', SUITE: 'test-seti' } as const
// Adın altında en fazla bu kadar API adı yazılır; fazlası "+2" olur, tamamı fareyle üzerine gelince görünür.
const MAX_APIS = 2

type Props = {
  targets: TargetStatus[]
  // Satır anahtarı ("SCENARIO:12") → senaryonun/setin dokunduğu API'ler, ilk geçtikleri sırayla.
  apis: Record<string, ProjectRef[]>
  live: Record<string, LiveState>
  busy: boolean
  onRun: (target: TargetStatus) => void
}

function dateTime(iso: string): string {
  return new Date(iso).toLocaleString('tr-TR', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })
}

// Senaryolar ve test setleri tablosu: dashboard'un ana bölümü. Her satır bir senaryo ya da set.
// Toplu çalıştırma sürerken satırın "Son sonuç" hücresi canlı durumu gösterir (sırada → çalışıyor → geçti/kaldı).
export default function TargetTable({ targets, apis, live, busy, onRun }: Props) {
  const [onlyFailing, setOnlyFailing] = useState(false)
  const [openKey, setOpenKey] = useState<string | null>(null)

  const failingCount = targets.filter((t) => isFailing(t, live[targetKey(t)])).length
  const shown = onlyFailing ? targets.filter((t) => isFailing(t, live[targetKey(t)])) : targets
  const openTarget = shown.find((t) => targetKey(t) === openKey) ?? null

  if (targets.length === 0) {
    return (
      <p className="mb-0 text-muted">
        Henüz senaryo ya da test seti yok. <Link to="/scenarios" className="link link-primary">Senaryo oluştur →</Link>
      </p>
    )
  }

  return (
    <>
      <div className="mb-3 btn-group" role="group" aria-label="Gösterilecek satırlar">
        <button type="button" className={`btn btn-sm ${onlyFailing ? 'btn-outline-neutral' : 'btn-neutral'}`}
          aria-pressed={!onlyFailing} onClick={() => setOnlyFailing(false)}>
          Tümü ({targets.length})
        </button>
        <button type="button" className={`btn btn-sm ${onlyFailing ? 'btn-neutral' : 'btn-outline-neutral'}`}
          aria-pressed={onlyFailing} onClick={() => setOnlyFailing(true)}>
          Kalanlar ({failingCount})
        </button>
      </div>

      {shown.length === 0 ? (
        <p className="mb-0 text-muted">Kalan senaryo ya da test seti yok.</p>
      ) : (
        // relative: içerideki sr-only (absolute) metin kaydırma kutusundan taşıp sayfayı genişletmesin.
        <div className="relative overflow-x-auto">
          <table className="table whitespace-nowrap">
            <thead>
              <tr>
                <th scope="col" className="ps-0">Ad</th>
                <th scope="col">Son sonuç</th>
                <th scope="col">Son çalışma</th>
                <th scope="col" className="text-end">Dönemde başarı</th>
                <th scope="col">Son 10</th>
                <th scope="col" className="pe-0"><span className="sr-only">İşlemler</span></th>
              </tr>
            </thead>
            <tbody>
              {shown.map((target) => {
                const key = targetKey(target)
                const state = live[key]
                const open = openKey === key
                const hasDetail = target.lastRunId !== null || state?.status === 'done'
                return (
                    <tr key={key} className={open ? 'table-active' : undefined}>
                      <td className="ps-0">
                        <button type="button" className="inline-flex items-center gap-1.5 text-start font-semibold disabled:font-semibold"
                          onClick={() => setOpenKey(open ? null : key)} disabled={!hasDetail}
                          aria-expanded={hasDetail ? open : undefined}>
                          {hasDetail && (open ? <ChevronDown size={16} aria-hidden /> : <ChevronRight size={16} aria-hidden />)}
                          {target.name}
                        </button>
                        <span className="badge badge-subtle-neutral ms-2 font-normal">{kindLabels[target.kind]}</span>
                        <ApiNames apis={apis[key] ?? []} />
                      </td>
                      <td><LastResult target={target} state={state} /></td>
                      <td className="text-muted">
                        {target.lastRunAt === null ? '—' : dateTime(target.lastRunAt)}
                        {target.lastScheduled && (
                          <Clock size={14} className="ms-1 inline align-[-2px]" aria-label="Zamanlayıcı başlattı" />
                        )}
                      </td>
                      <td className="text-end tabular-nums">
                        {target.runs === 0 ? <span className="text-muted">—</span> : (
                          <span title={`${target.passedRuns}/${target.runs} çalıştırma geçti`}>
                            {percent(target.passedRuns / target.runs)}
                            <span className="ms-1 text-sm text-muted">({target.runs})</span>
                          </span>
                        )}
                      </td>
                      <td><RecentDots recent={target.recent} /></td>
                      <td className="pe-0 text-end">
                        <Link to={`/runs?tur=${historyTabs[target.kind]}`} className="btn btn-text-primary btn-sm">Geçmiş</Link>
                        <button type="button" className="btn btn-outline-primary btn-sm ms-1 inline-flex items-center gap-1"
                          onClick={() => onRun(target)} disabled={busy} aria-label={`${target.name} çalıştır`}>
                          <Play size={14} aria-hidden /> Çalıştır
                        </button>
                      </td>
                    </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}

      {/* Açılan satırın sonucu tablonun altında: tablo dar ekranda yana kayarken ayrıntı kesilmesin.
          key: başka satır açılınca sonuç bileşeni sıfırdan kurulsun. */}
      {openTarget && <Detail key={openKey} target={openTarget} state={live[openKey!]} />}
    </>
  )
}

// Senaryonun hangi API'lere dokunduğu: adın altında soluk, tek satır. Tür rozetiyle karışmasın diye rozet değil düz metin.
// ps-[22px]: adın solundaki ok simgesi (16px) + boşluk kadar içeriden başlar, ad ile hizalı durur.
function ApiNames({ apis }: { apis: ProjectRef[] }) {
  if (apis.length === 0) return null
  const shown = apis.slice(0, MAX_APIS).map((a) => a.name).join(' · ')
  const rest = apis.length - MAX_APIS
  return (
    <div className="mt-0.5 ps-[22px] text-sm text-muted" title={apis.map((a) => a.name).join(', ')}>
      <span className="sr-only">API'ler: </span>
      {shown}
      {rest > 0 && <span className="ms-1">+{rest}</span>}
    </div>
  )
}

// Canlı durumu varsa onu (bu oturumda çalıştırıldı), yoksa son kayıtlı sonucu "kalan" sayar.
function isFailing(target: TargetStatus, state: LiveState | undefined): boolean {
  if (state?.status === 'done') return !state.passed
  if (state?.status === 'error') return true
  return target.lastPassed === false
}

function ResultBadge({ passed, passedCount, totalCount }: { passed: boolean; passedCount: number | null; totalCount: number | null }) {
  return (
    <>
      <span className={`badge ${passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}>{passed ? 'GEÇTİ' : 'KALDI'}</span>
      {passedCount !== null && totalCount !== null && (
        <span className="ms-2 text-sm text-muted tabular-nums">{passedCount}/{totalCount}</span>
      )}
    </>
  )
}

function LastResult({ target, state }: { target: TargetStatus; state: LiveState | undefined }) {
  switch (state?.status) {
    case 'queued':
      return <span className="text-sm text-muted">Sırada</span>
    case 'running':
      return (
        <span className="inline-flex items-center gap-1.5 text-sm text-primary" role="status">
          <Loader2 size={14} className="animate-spin" aria-hidden /> Çalışıyor…{state.progress && ` ${state.progress}`}
        </span>
      )
    case 'skipped':
      // Uzun neden tabloyu yana taşırmasın: kısaltılır, tamamı fareyle üzerine gelince (title) görünür.
      return <span className="inline-block max-w-64 truncate align-middle text-sm text-warning" title={state.reason}>Atlandı: {state.reason}</span>
    case 'error':
      return <span className="inline-block max-w-64 truncate align-middle text-sm text-danger" title={state.message}>Hata: {state.message}</span>
    case 'done':
      return <ResultBadge passed={state.passed} passedCount={state.passedCount} totalCount={state.totalCount} />
  }
  if (target.lastPassed === null) return <span className="text-sm text-muted">Hiç çalışmadı</span>
  return <ResultBadge passed={target.lastPassed} passedCount={target.lastPassedCount} totalCount={target.lastTotalCount} />
}

// Son 10 çalıştırma: soldan sağa eskiden yeniye. Renk tek başına anlam taşımasın diye ekran okuyucuya metin de var.
function RecentDots({ recent }: { recent: boolean[] }) {
  if (recent.length === 0) return <span className="text-muted">—</span>
  const passed = recent.filter(Boolean).length
  return (
    <span className="inline-flex items-center gap-1" role="img"
      aria-label={`Son ${recent.length} çalıştırmanın ${passed} tanesi geçti`}>
      {recent.map((ok, i) => (
        <span key={i} className="inline-block size-2.5 rounded-full"
          style={{ background: ok ? 'var(--viz-good)' : 'var(--viz-critical)' }} />
      ))}
    </span>
  )
}

// Açılan ayrıntı: bu oturumda çalıştırıldıysa o sonuç, değilse son kaydın geçmişten okunan sonucu.
function Detail({ target, state }: { target: TargetStatus; state: LiveState | undefined }) {
  const [detail, setDetail] = useState<RunDetail | null>(null)
  const [error, setError] = useState<string | null>(null)
  const liveResult = state?.status === 'done' ? state.result : null

  useEffect(() => {
    if (liveResult || target.lastRunId === null) return
    let ignore = false
    getRun(target.lastRunId)
      .then((loaded) => { if (!ignore) setDetail(loaded) })
      .catch((e) => { if (!ignore) setError(errorMessage(e)) })
    return () => { ignore = true }
  }, [liveResult, target.lastRunId])

  if (liveResult?.kind === 'SCENARIO') return <ScenarioRunResult result={liveResult.value} />
  if (liveResult?.kind === 'SUITE') return <SuiteRunResult result={liveResult.value} />
  if (error) return <div className="alert alert-subtle-danger mt-3" role="alert">{error}</div>
  // Son çalıştırma yarıda kaldıysa sonucu yok.
  if (detail && detail.result === null) return <p className="mt-3 mb-0 text-muted">{missingResultMessage(detail.summary)}</p>
  if (detail?.kind === 'SCENARIO' && detail.result) return <ScenarioRunResult result={detail.result} />
  if (detail?.kind === 'SUITE' && detail.result) return <SuiteRunResult result={detail.result} />
  return <p className="mt-3 mb-0 text-muted">Yükleniyor…</p>
}
