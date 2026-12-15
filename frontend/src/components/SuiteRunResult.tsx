import { CheckCircle2, ChevronDown, ChevronRight, XCircle } from 'lucide-react'
import { useState } from 'react'
import { environmentsLabel } from '../api/environments'
import type { SuiteRunResponse } from '../api/testSuites'
import TestRunResult from './TestRunResult'

// Takım sonucu: özet ("8/10 test başarılı") ve test listesi. Bir teste tıklanınca ayrıntılı sonucu
// (doğrulamalar, istek/yanıt) altında açılır. Görünüm ScenarioRunResult ile aynı düzende.
// Her testin "referansı sıfırla" düğmesi testin kendi projesiyle çalışır; fallbackProjectId eski kayıtlar için.
// Takım birden çok projeyi kapsıyorsa her satırda testin projesi ve çalıştığı ortam görünür.
type Props = { result: SuiteRunResponse; fallbackProjectId?: number }

export default function SuiteRunResult({ result, fallbackProjectId }: Props) {
  const projectNames = new Map((result.environments ?? []).map((e) => [e.projectId, e.projectName]))
  const multiProject = projectNames.size > 1
  // Başta ilk kalan test açık gelsin.
  const firstFailed = result.results.findIndex((r) => !r.passed)
  const [openIndex, setOpenIndex] = useState<number | null>(firstFailed === -1 ? null : firstFailed)

  return (
    <div className="mt-6 border-t border-subtle pt-5">
      <div className="mb-4 flex flex-wrap items-center gap-3">
        <span className={`badge ${result.passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}>
          {result.passed ? 'GEÇTİ' : 'KALDI'}
        </span>
        <span className="font-semibold">{result.suiteName}</span>
        <span className="text-sm text-muted">
          {environmentsLabel(result.environments, result.environmentName)} · {new Date(result.startedAt).toLocaleTimeString('tr-TR')} · {result.durationMs} ms
        </span>
        <span className="text-sm text-muted">
          {result.passedTests}/{result.totalTests} test başarılı
        </span>
      </div>

      {result.stopReason && (
        // Sınır yüzünden durduğunu açıkça söyle: yoksa "neden 3 testten 1'i çalıştı?" sorusu cevapsız kalır.
        <div role="alert" className="alert alert-subtle-warning mb-4">
          {result.stopReason}
        </div>
      )}

      <ol className="flex list-none flex-col gap-2 ps-0">
        {result.results.map((test, index) => {
          const open = openIndex === index
          return (
            <li key={index} className="rounded-md border border-subtle">
              <button
                type="button"
                className="flex w-full items-center gap-3 px-3 py-2 text-start"
                onClick={() => setOpenIndex(open ? null : index)}
                aria-expanded={open}
              >
                {test.passed ? (
                  <CheckCircle2 size={18} className="text-success" aria-hidden />
                ) : (
                  <XCircle size={18} className="text-danger" aria-hidden />
                )}
                <span className="w-6 text-sm text-muted">{index + 1}.</span>
                {multiProject && (
                  <span className="badge badge-subtle-neutral whitespace-nowrap">
                    {projectNames.get(test.projectId ?? -1)} · {test.environmentName}
                  </span>
                )}
                <span className="font-semibold">{test.testCaseName}</span>
                <span className="text-sm text-muted">{test.passed ? 'Geçti' : 'Kaldı'}</span>
                {test.exchange ? (
                  <span className="text-sm text-muted">
                    HTTP {test.exchange.status} · {test.exchange.durationMs} ms
                  </span>
                ) : (
                  // İstek hiç gönderilemediyse (tanımsız değişken, izinsiz adres...) nedeni hemen görünsün.
                  test.error && <span className="truncate text-sm text-danger">{test.error}</span>
                )}
                <span className="ms-auto text-muted">{open ? <ChevronDown size={16} /> : <ChevronRight size={16} />}</span>
              </button>
              {open && (
                <div className="px-3 pb-3">
                  <TestRunResult result={test} projectId={test.projectId ?? fallbackProjectId} />
                </div>
              )}
            </li>
          )
        })}
      </ol>
    </div>
  )
}
