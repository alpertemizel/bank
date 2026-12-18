import { CheckCircle2, XCircle } from 'lucide-react'
import type { RunAttempt, TestRunResponse } from '../api/testCases'
import { assertionTypeLabels, operatorLabels } from './AssertionsEditor'
import RegressionPanel from './RegressionPanel'
import ResponseViewer from './ResponseViewer'
import { resultBadge } from './runStatus'

// Geçti/kaldı simgesi. Renk tek başına anlam taşımasın diye yanında metin de var (erişilebilirlik).
function PassIcon({ passed }: { passed: boolean }) {
  return passed ? (
    <CheckCircle2 size={16} className="text-success" aria-label="Geçti" />
  ) : (
    <XCircle size={16} className="text-danger" aria-label="Kaldı" />
  )
}

function formatWait(ms: number): string {
  return ms >= 1000 && ms % 1000 === 0 ? `${ms / 1000} sn` : `${ms} ms`
}

// Tekrar denemelerin özeti: her deneme bir satır, aradaki beklemelerle.
function AttemptList({ attempts }: { attempts: RunAttempt[] }) {
  return (
    <div className="mb-4">
      <h3 className="mb-1 text-sm font-semibold">Denemeler</h3>
      <ol className="flex list-none flex-col gap-1 ps-0 text-sm">
        {attempts.map((a) => (
          <li key={a.number}>
            {a.waitedMs !== null && <span className="text-muted">{formatWait(a.waitedMs)} beklendi · </span>}
            <span className="font-semibold">{a.number}. deneme:</span>{' '}
            {a.status !== null ? `HTTP ${a.status}` : <span className="text-danger">{a.error}</span>}
            <span className="text-muted"> · {a.durationMs} ms</span>
            {a.note && <div className="text-warning">{a.note}</div>}
          </li>
        ))}
      </ol>
    </div>
  )
}

type Props = {
  result: TestRunResponse
  // Verilirse regresyon bölümünde "yeni referans yap / sıfırla" düğmeleri çıkar.
  projectId?: number
  // Geçmişten açılan sonuçta kaydın id'si; yoksa sonucun kendi runId'si kullanılır.
  runId?: number | null
}

// Bir test çalıştırmasının sonucu: özet, doğrulama tablosu, çekilen değişkenler, regresyon ve istek/yanıt.
export default function TestRunResult({ result, projectId, runId }: Props) {
  const passedCount = result.assertions.filter((a) => a.passed).length
  const badge = resultBadge(result)

  return (
    <div className="mt-6 border-t border-subtle pt-5">
      <div className="mb-4 flex flex-wrap items-center gap-3">
        <span className={`badge ${badge.className}`}>{badge.label}</span>
        <span className="font-semibold">{result.testCaseName}</span>
        <span className="text-sm text-muted">
          {result.environmentName} · {new Date(result.startedAt).toLocaleTimeString('tr-TR')}
        </span>
        {result.error === null && (
          <span className="text-sm text-muted">
            {passedCount}/{result.assertions.length} doğrulama geçti
          </span>
        )}
      </div>

      {result.error &&
        (result.ambiguous ? (
          // Mesaj kendisi "Sonuç belirsiz: …" diye başlıyor ve ne yapılacağını söylüyor.
          <div className="alert alert-subtle-warning mb-4" role="alert">{result.error}</div>
        ) : (
          <div className="alert alert-subtle-danger mb-4" role="alert">
            İstek gönderilemedi: {result.error}
          </div>
        ))}

      {result.attempts && result.attempts.length > 0 && <AttemptList attempts={result.attempts} />}

      {result.assertions.length > 0 && (
        <div className="mb-4 overflow-x-auto">
          <table className="table">
            <thead>
              <tr>
                <th scope="col" className="ps-0"></th>
                <th scope="col">Doğrulama</th>
                <th scope="col">Beklenen</th>
                <th scope="col">Gerçek</th>
              </tr>
            </thead>
            <tbody>
              {result.assertions.map((a, index) => (
                <tr key={index}>
                  <td className="ps-0"><PassIcon passed={a.passed} /></td>
                  <td className="whitespace-nowrap">
                    {assertionTypeLabels[a.type]}
                    {a.target && <code className="ms-1">{a.target}</code>} {operatorLabels[a.operator]}
                  </td>
                  <td className="font-mono break-all">
                    {a.expected}
                    {/* Formülde sonucun nereden geldiği: değişkenlerin yerine değerleri yazılmış hali. */}
                    {a.calculation && (
                      <div className="text-sm text-muted">
                        <span className="font-serif italic">ƒx</span> {a.calculation}
                      </div>
                    )}
                  </td>
                  <td className="font-mono break-all">
                    {a.actual}
                    {a.message && <div className="text-sm text-danger">{a.message}</div>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {result.extractions.length > 0 && (
        <div className="mb-4">
          <h3 className="mb-2 text-sm font-semibold">Çekilen değişkenler</h3>
          <ul className="flex flex-col gap-1 text-sm">
            {result.extractions.map((e) => (
              <li key={e.variable} className="flex items-center gap-2">
                <PassIcon passed={e.passed} />
                <code>{`{{${e.variable}}}`}</code>
                <span className="text-muted">←</span>
                <code className="text-muted">{e.expression}</code>
                {e.passed && e.value === null && e.message ? (
                  // İsteğe bağlı değişken yanıtta yoktu: test geçti, değişken boş.
                  <span className="text-muted">{e.message}</span>
                ) : e.passed ? (
                  <span className="font-mono break-all">= {e.value}</span>
                ) : (
                  <span className="text-danger">{e.message}</span>
                )}
              </li>
            ))}
          </ul>
        </div>
      )}

      {result.regression && (
        <RegressionPanel
          regression={result.regression}
          projectId={projectId}
          testCaseId={result.testCaseId}
          environmentId={result.environmentId}
          runId={runId ?? result.runId}
        />
      )}

      {result.exchange && <ResponseViewer result={result.exchange} />}
    </div>
  )
}
