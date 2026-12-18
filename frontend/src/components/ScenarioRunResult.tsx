import {
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Eraser,
  GitBranch,
  MinusCircle,
  RefreshCw,
  Timer,
  TriangleAlert,
  Variable,
  XCircle,
} from 'lucide-react'
import { useState } from 'react'
import { environmentsLabel } from '../api/environments'
import {
  runCounts,
  type AssignedVariable,
  type IterationResult,
  type PollSummary,
  type ScenarioRunResponse,
  type ScenarioStepResult,
  type StepStatus,
  type StepType,
} from '../api/scenarios'
import StepProject from './StepProject'
import TestRunResult from './TestRunResult'

const statusLabels: Record<StepStatus, string> = {
  PASSED: 'Geçti',
  FAILED: 'Kaldı',
  SKIPPED: 'Atlandı',
  AMBIGUOUS: 'Belirsiz',
}

// Kullanıcının önce bakmak isteyeceği durumlar: kalan ve belirsiz (işlem yapıldı mı bilinmiyor).
function needsAttention(status: StepStatus): boolean {
  return status === 'FAILED' || status === 'AMBIGUOUS'
}

function messageColor(status: StepStatus): string {
  if (status === 'FAILED') return 'text-danger'
  if (status === 'AMBIGUOUS') return 'text-warning'
  return 'text-muted'
}

function StatusIcon({ status }: { status: StepStatus }) {
  if (status === 'PASSED') return <CheckCircle2 size={18} className="text-success" aria-hidden />
  if (status === 'FAILED') return <XCircle size={18} className="text-danger" aria-hidden />
  if (status === 'AMBIGUOUS') return <TriangleAlert size={18} className="text-warning" aria-hidden />
  return <MinusCircle size={18} className="text-muted" aria-hidden />
}

// Senaryo sonucu: özet ("3/3 adım başarılı") ve adım listesi. Bir adıma tıklanınca o adımın ayrıntılı
// test sonucu (doğrulamalar, çekilen değişkenler, istek/yanıt) altında açılır.
// Veri setli çalıştırmada adım listesi yerine iterasyon tablosu gelir: her satır veri setinin bir satırı;
// tıklanınca o iterasyonun adımları açılır.
// Her adımın regresyon bölümündeki "referansı sıfırla" düğmesi adımın kendi projesiyle çalışır.
// fallbackProjectId: projesi kayıtlı olmayan eski adımlar için (V14 öncesi tek projeli kayıtlar).
type Props = { result: ScenarioRunResponse; fallbackProjectId?: number }

export default function ScenarioRunResult({ result, fallbackProjectId }: Props) {
  const counts = runCounts(result)
  // Yalnızca ana adımlar: belirsiz bir temizlik adımı senaryonun sonucunu değiştirmez, temizlik uyarısında görünür.
  const ambiguousSteps = [...result.steps, ...(result.iterations ?? []).flatMap((it) => it.steps)].filter(
    (s) => s.status === 'AMBIGUOUS' && s.phase !== 'CLEANUP',
  ).length
  return (
    <div className="mt-6 border-t border-subtle pt-5">
      <div className="mb-4 flex flex-wrap items-center gap-3">
        <span className={`badge ${result.passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}>
          {result.passed ? 'GEÇTİ' : 'KALDI'}
        </span>
        {ambiguousSteps > 0 && (
          <span className="badge badge-subtle-warning" title="İşlemin yapılıp yapılmadığı bilinmiyor; ayrıca kontrol edin">
            {ambiguousSteps} BELİRSİZ ADIM
          </span>
        )}
        <span className="font-semibold">{result.scenarioName}</span>
        <span className="text-sm text-muted">
          {environmentsLabel(result.environments, result.environmentName)} · {new Date(result.startedAt).toLocaleTimeString('tr-TR')} · {result.durationMs} ms
        </span>
        <span className="text-sm text-muted">
          {counts.passed}/{counts.total} {counts.unit} başarılı
          {result.iterations && ` · ${result.passedSteps}/${result.totalSteps} adım`}
        </span>
      </div>

      {result.stopReason && (
        // Sınır yüzünden durduğunu açıkça söyle: yoksa "neden 3 testten 1'i çalıştı?" sorusu cevapsız kalır.
        <div role="alert" className="alert alert-subtle-warning mb-4">
          {result.stopReason}
        </div>
      )}

      {result.cleanupWarning && (
        // Senaryo geçmiş olsa da ortamda test verisi kalmış olabilir; kullanıcı elle temizlemek isteyebilir.
        <div role="alert" className="alert alert-subtle-warning mb-4 flex items-start gap-2">
          <Eraser size={16} className="mt-0.5 shrink-0" aria-hidden />
          <span>{result.cleanupWarning}</span>
        </div>
      )}

      {result.iterations ? (
        <IterationTable result={result} iterations={result.iterations} fallbackProjectId={fallbackProjectId} />
      ) : (
        <StepList steps={result.steps} fallbackProjectId={fallbackProjectId} />
      )}
    </div>
  )
}

// Veri setli çalıştırmanın iterasyonları. Başta ilk kalan iterasyon açık gelir.
function IterationTable({ result, iterations, fallbackProjectId }: {
  result: ScenarioRunResponse
  iterations: IterationResult[]
  fallbackProjectId?: number
}) {
  const firstFailed = iterations.find((it) => needsAttention(it.status))?.index ?? null
  const [openIndex, setOpenIndex] = useState<number | null>(firstFailed)
  const stepCount = result.totalIterations ? Math.round(result.totalSteps / result.totalIterations) : 0

  return (
    <>
      <p className="mb-3 text-sm text-muted">
        {result.dataset && <>Veri seti: <strong>{result.dataset.name}</strong>. </>}
        Her satır ayrı bir iterasyon: kendi değişkenleriyle sıfırdan başlar, kalan bir satır diğerlerini durdurmaz.
        Veri setli çalıştırmada regresyon karşılaştırması yapılmaz (her satırın yanıtı farklıdır).
      </p>
      <ol className="flex list-none flex-col gap-2 ps-0">
        {iterations.map((iteration) => {
          const open = openIndex === iteration.index
          return (
            <li key={iteration.index} className="rounded-md border border-subtle">
              <button
                type="button"
                className="flex w-full items-center gap-3 px-3 py-2 text-start disabled:cursor-default"
                onClick={() => setOpenIndex(open ? null : iteration.index)}
                disabled={iteration.steps.length === 0}
                aria-expanded={open}
              >
                <StatusIcon status={iteration.status} />
                <span className="w-10 text-sm text-muted tabular-nums">#{iteration.index}</span>
                <span className="min-w-0 truncate font-mono text-sm" title={dataSummary(iteration.data)}>
                  {dataSummary(iteration.data)}
                </span>
                {iteration.cleanupWarning && (
                  <span className="shrink-0 text-warning" title={iteration.cleanupWarning}>
                    <Eraser size={14} aria-label="Temizlik tamamlanamadı" />
                  </span>
                )}
                <span className="ms-auto shrink-0 text-sm text-muted tabular-nums">
                  {iteration.status === 'SKIPPED'
                    ? 'Çalışmadı'
                    : `${iteration.passedSteps}/${stepCount} adım · ${iteration.durationMs} ms`}
                </span>
                {iteration.steps.length > 0 && (
                  <span className="shrink-0 text-muted">{open ? <ChevronDown size={16} /> : <ChevronRight size={16} />}</span>
                )}
              </button>
              {open && (
                <div className="border-t border-subtle px-3 py-3">
                  {!iteration.detailed && (
                    <p className="mb-2 text-sm text-muted">
                      Bu iterasyonun istek ve yanıt içerikleri saklanmadı (yalnızca ilk 20 ve kalan 20 iterasyonunki
                      saklanır); durum, süre ve doğrulama sonuçları aşağıda.
                    </p>
                  )}
                  {iteration.cleanupWarning && (
                    <p className="mb-2 text-sm text-warning">{iteration.cleanupWarning}</p>
                  )}
                  <StepList steps={iteration.steps} fallbackProjectId={fallbackProjectId} />
                </div>
              )}
            </li>
          )
        })}
      </ol>
    </>
  )
}

// Satırın değerleri tek satırda: "amount=1000 · currency=KGS". Boş değer "" olarak görünür.
function dataSummary(data: Record<string, string>): string {
  return Object.entries(data)
    .map(([column, value]) => `${column}=${value === '' ? '""' : value}`)
    .join(' · ')
}

// Adım listesi: veri setsiz çalıştırmada doğrudan, veri setlide her iterasyonun içinde.
// Satırda: durum, anahtar, ad, (test adımında) HTTP durumu ve süre, (varsa) durumun açıklaması ("Koşul
// sağlanmadı…", "2000 ms beklendi.") ve koşul. Açılınca test adımında ayrıntılı sonuç, atama adımında atananlar,
// sorgula adımında sorguların listesi ve son sorgunun ayrıntılı sonucu.
function StepList({ steps, fallbackProjectId }: { steps: ScenarioStepResult[]; fallbackProjectId?: number }) {
  // Başta ilk kalan adım açık gelsin: kullanıcı en çok onu merak eder.
  const firstFailed = steps.find((s) => needsAttention(s.status))?.position ?? null
  const [openPosition, setOpenPosition] = useState<number | null>(firstFailed)

  // Temizlik adımları (Faz 4c) ayrı bir başlığın altında; eski kayıtlarda phase yok, hepsi ana adım.
  const main = steps.filter((s) => s.phase !== 'CLEANUP')
  const cleanup = steps.filter((s) => s.phase === 'CLEANUP')

  function renderStep(step: ScenarioStepResult) {
    const open = openPosition === step.position
    const hasDetail = step.result !== null || (step.variables?.length ?? 0) > 0 || !!step.poll
    return (
      <li key={step.position} className="rounded-md border border-subtle">
        <button
          type="button"
          className="flex w-full flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2 text-start disabled:cursor-default"
          onClick={() => setOpenPosition(open ? null : step.position)}
          // Atlanan ya da bekleme adımında açılacak bir şey yok.
          disabled={!hasDetail}
          aria-expanded={hasDetail ? open : undefined}
        >
          <StatusIcon status={step.status} />
          <span className="w-6 text-sm text-muted">{step.position}.</span>
          {/* Adım anahtarı ({{steps.anahtar.x}}); Faz 2 öncesi geçmiş kayıtlarında yok. */}
          {step.key && <code className="text-sm text-muted">{step.key}</code>}
          <StepTypeIcon type={step.type} />
          <StepProject name={step.projectName ?? undefined} />
          {/* name: Faz 3b'den önceki kayıtlarda yok; o kayıtlarda her adım bir testti. */}
          <span className={step.status === 'SKIPPED' ? 'text-muted' : 'font-semibold'}>
            {step.name ?? step.testCaseName}
          </span>
          <span className="text-sm text-muted">{statusLabels[step.status]}</span>
          {step.result?.exchange && (
            <span className="text-sm text-muted">
              HTTP {step.result.exchange.status} · {step.result.exchange.durationMs} ms
            </span>
          )}
          {step.message && (
            <span className={`text-sm ${messageColor(step.status)}`}>{step.message}</span>
          )}
          {hasDetail && (
            <span className="ms-auto text-muted">{open ? <ChevronDown size={16} /> : <ChevronRight size={16} />}</span>
          )}
          {step.condition && (
            // basis-full: koşul kendi satırında, satırın tüm genişliğinde.
            <span className="ms-9 basis-full font-mono text-xs text-muted">
              <GitBranch size={12} className="me-1 inline" aria-label="Koşul" />
              {step.condition}
            </span>
          )}
        </button>
        {open && step.variables && step.variables.length > 0 && (
          <div className="px-3 pb-3">
            {step.type === 'REQUEST' || step.type === 'POLL'
              ? <InputValues inputs={step.variables} />
              : <AssignedVariables variables={step.variables} />}
          </div>
        )}
        {open && step.poll && (
          <div className="px-3 pb-3">
            <PollAttempts poll={step.poll} />
          </div>
        )}
        {open && step.result && (
          <div className="px-3 pb-3">
            {step.poll && (
              // Koşul sağlanmadıysa son yanıtın doğrulamaları geçmiş olabilir (HTTP 200) ama adım yine kalır;
              // aşağıdaki GEÇTİ rozeti çelişki gibi görünmesin.
              <div className="mb-1 text-sm">
                <span className="font-semibold">Son sorgunun sonucu</span>
                {!step.poll.satisfied && (
                  <span className="text-muted"> · doğrulamaları geçse de koşul sağlanmadığı için adım kaldı</span>
                )}
              </div>
            )}
            <TestRunResult result={step.result} projectId={step.result.projectId ?? fallbackProjectId} />
          </div>
        )}
      </li>
    )
  }

  return (
    <>
      <ol className="flex list-none flex-col gap-2 ps-0">{main.map(renderStep)}</ol>
      {cleanup.length > 0 && (
        <>
          <div className="mt-4 mb-2 flex flex-wrap items-center gap-x-2 text-sm">
            <Eraser size={14} className="text-muted" aria-hidden />
            <span className="font-semibold">Temizlik</span>
            <span className="text-muted">· ana adımlar nasıl biterse bitsin çalışır; sonucu senaryonun sonucunu değiştirmez</span>
          </div>
          <ol className="flex list-none flex-col gap-2 ps-0">{cleanup.map(renderStep)}</ol>
        </>
      )}
    </>
  )
}

// Test adımında simge yok (proje ve ad yeterli); bekleme, atama ve sorgula adımları simgesiyle ayırt edilir.
function StepTypeIcon({ type }: { type?: StepType | null }) {
  if (type === 'DELAY') return <Timer size={14} className="text-muted" aria-label="Bekleme adımı" />
  if (type === 'POLL') return <RefreshCw size={14} className="text-muted" aria-label="Sorgula adımı" />
  if (type === 'SET_VARIABLE') return <Variable size={14} className="text-muted" aria-label="Değişken atama adımı" />
  return null
}

// Sorgula adımının sorguları: her satırda yanıtın durum kodu ve koşulun değerleri yazılmış hali. Yalnızca son 20
// sorgu saklanır; daha fazlası olduysa kaçının gösterilmediği yazılır.
function PollAttempts({ poll }: { poll: PollSummary }) {
  const hidden = poll.count - poll.attempts.length
  return (
    <>
      <div className="mb-1 text-sm">
        <span className="font-semibold">Sorgular</span>
        <span className="text-muted"> · bitiş koşulu </span>
        <code className="text-sm">{poll.until}</code>
      </div>
      {hidden > 0 && <p className="mb-1 text-xs text-muted">İlk {hidden} sorgu gösterilmiyor.</p>}
      <ol className="mb-0 flex list-none flex-col gap-0.5 ps-0 text-sm">
        {poll.attempts.map((a) => (
          <li key={a.number} className="flex flex-wrap items-center gap-x-2">
            {a.holds ? (
              <CheckCircle2 size={14} className="text-success" aria-label="Koşul sağlandı" />
            ) : (
              <MinusCircle size={14} className="text-muted" aria-label="Koşul henüz sağlanmadı" />
            )}
            <span className="w-16 text-muted">{a.number}. sorgu</span>
            <span className="w-20 text-muted">{a.httpStatus === null ? 'yanıt yok' : `HTTP ${a.httpStatus}`}</span>
            {a.values !== null && <code className="text-sm">{a.values}</code>}
            {a.error && <span className="text-xs text-muted">({a.error})</span>}
            <span className="ms-auto text-xs text-muted">{a.durationMs} ms</span>
          </li>
        ))}
      </ol>
    </>
  )
}

// Test adımının girdi eşlemeleri (Faz 7): testin değişkeni ← şablon = bu çalıştırmadaki değeri (maskeli).
function InputValues({ inputs }: { inputs: AssignedVariable[] }) {
  return (
    <table className="table table-sm mb-0 text-sm">
      <thead>
        <tr>
          <th scope="col" className="ps-0">Girdi</th>
          <th scope="col">Kaynak</th>
          <th scope="col">Değer</th>
        </tr>
      </thead>
      <tbody>
        {inputs.map((v) => (
          <tr key={v.name}>
            <td className="ps-0 font-mono">{`{{${v.name}}}`}</td>
            <td className="font-mono text-muted">{v.formula}</td>
            <td className={v.error ? 'text-danger' : 'font-mono font-semibold'}>{v.error ?? v.value}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

// "Değişken ata" adımının atadıkları: ad = formül → değerleri yazılmış hali = sonuç (ya da hata).
function AssignedVariables({ variables }: { variables: AssignedVariable[] }) {
  return (
    <table className="table table-sm mb-0 text-sm">
      <thead>
        <tr>
          <th scope="col" className="ps-0">Değişken</th>
          <th scope="col">Formül</th>
          <th scope="col">Hesap</th>
          <th scope="col">Sonuç</th>
        </tr>
      </thead>
      <tbody>
        {variables.map((v) => (
          <tr key={v.name}>
            <td className="ps-0 font-mono">{v.name}</td>
            <td className="font-mono text-muted">{v.formula}</td>
            <td className="font-mono text-muted">{v.calculation}</td>
            <td className={v.error ? 'text-danger' : 'font-mono font-semibold'}>{v.error ?? v.value}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
