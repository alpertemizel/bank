import { CheckCircle2, ChevronDown, ChevronRight, MinusCircle, XCircle } from 'lucide-react'
import { useState } from 'react'
import { environmentsLabel } from '../api/environments'
import type { ScenarioRunResponse, StepStatus } from '../api/scenarios'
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
// Her adımın regresyon bölümündeki "referansı sıfırla" düğmesi adımın kendi projesiyle çalışır.
// fallbackProjectId: projesi kayıtlı olmayan eski adımlar için (V14 öncesi tek projeli kayıtlar).
type Props = { result: ScenarioRunResponse; fallbackProjectId?: number }

export default function ScenarioRunResult({ result, fallbackProjectId }: Props) {
  // Başta ilk kalan adım açık gelsin: kullanıcı en çok onu merak eder.
  const firstFailed = result.steps.find((s) => s.status === 'FAILED')?.position ?? null
  const [openPosition, setOpenPosition] = useState<number | null>(firstFailed)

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
          {result.passedSteps}/{result.totalSteps} adım başarılı
        </span>
      </div>

      {result.stopReason && (
        // Sınır yüzünden durduğunu açıkça söyle: yoksa "neden 3 testten 1'i çalıştı?" sorusu cevapsız kalır.
        <div role="alert" className="alert alert-subtle-warning mb-4">
          {result.stopReason}
        </div>
      )}

      <ol className="flex list-none flex-col gap-2 ps-0">
        {result.steps.map((step) => {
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
    </div>
  )
}
