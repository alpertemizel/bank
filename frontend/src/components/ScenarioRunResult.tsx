import { CheckCircle2, ChevronDown, ChevronRight, MinusCircle, XCircle } from 'lucide-react'
import { useState } from 'react'
import { environmentsLabel } from '../api/environments'
import {
  runCounts,
  type IterationResult,
  type ScenarioRunResponse,
  type ScenarioStepResult,
  type StepStatus,
} from '../api/scenarios'
import StepProject from './StepProject'
import TestRunResult from './TestRunResult'

const statusLabels: Record<StepStatus, string> = {
  PASSED: 'Geçti',
  FAILED: 'Kaldı',
  SKIPPED: 'Atlandı',
}

function StatusIcon({ status }: { status: StepStatus }) {
  if (status === 'PASSED') return <CheckCircle2 size={18} className="text-success" aria-hidden />
  if (status === 'FAILED') return <XCircle size={18} className="text-danger" aria-hidden />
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
  return (
    <div className="mt-6 border-t border-subtle pt-5">
      <div className="mb-4 flex flex-wrap items-center gap-3">
        <span className={`badge ${result.passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}>
          {result.passed ? 'GEÇTİ' : 'KALDI'}
        </span>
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
  const firstFailed = iterations.find((it) => it.status === 'FAILED')?.index ?? null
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
function StepList({ steps, fallbackProjectId }: { steps: ScenarioStepResult[]; fallbackProjectId?: number }) {
  // Başta ilk kalan adım açık gelsin: kullanıcı en çok onu merak eder.
  const firstFailed = steps.find((s) => s.status === 'FAILED')?.position ?? null
  const [openPosition, setOpenPosition] = useState<number | null>(firstFailed)

  return (
    <ol className="flex list-none flex-col gap-2 ps-0">
      {steps.map((step) => {
        const open = openPosition === step.position
        return (
          <li key={step.position} className="rounded-md border border-subtle">
            <button
              type="button"
              className="flex w-full items-center gap-3 px-3 py-2 text-start disabled:cursor-default"
              onClick={() => setOpenPosition(open ? null : step.position)}
              // Atlanan adımın sonucu yok; açılacak bir şey yok.
              disabled={step.result === null}
              aria-expanded={open}
            >
              <StatusIcon status={step.status} />
              <span className="w-6 text-sm text-muted">{step.position}.</span>
              {/* Adım anahtarı ({{steps.anahtar.x}}); Faz 2 öncesi geçmiş kayıtlarında yok. */}
              {step.key && <code className="text-sm text-muted">{step.key}</code>}
              <StepProject name={step.projectName} />
              <span className={step.status === 'SKIPPED' ? 'text-muted' : 'font-semibold'}>{step.testCaseName}</span>
              <span className="text-sm text-muted">{statusLabels[step.status]}</span>
              {step.result?.exchange && (
                <span className="text-sm text-muted">
                  HTTP {step.result.exchange.status} · {step.result.exchange.durationMs} ms
                </span>
              )}
              {step.result !== null && (
                <span className="ms-auto text-muted">{open ? <ChevronDown size={16} /> : <ChevronRight size={16} />}</span>
              )}
            </button>
            {open && step.result && (
              <div className="px-3 pb-3">
                <TestRunResult result={step.result} projectId={step.result.projectId ?? fallbackProjectId} />
              </div>
            )}
          </li>
        )
      })}
    </ol>
  )
}
