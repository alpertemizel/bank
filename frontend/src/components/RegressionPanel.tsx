import { useState } from 'react'
import { errorMessage } from '../api/client'
import {
  acceptRunAsBaseline,
  deleteBaseline,
  type DifferenceType,
  type RegressionResult,
  type RegressionStatus,
} from '../api/regression'
import { useSession } from '../session/useSession'

const statusLabels: Record<RegressionStatus, string> = {
  BASELINE_CREATED: 'REFERANS ALINDI',
  PASSED: 'FARK YOK',
  FAILED: 'REGRESYON',
  NOT_COMPARED: 'KARŞILAŞTIRILMADI',
}

const statusBadges: Record<RegressionStatus, string> = {
  BASELINE_CREATED: 'badge-subtle-info',
  PASSED: 'badge-subtle-success',
  FAILED: 'badge-subtle-danger',
  NOT_COMPARED: 'badge-subtle-secondary',
}

const differenceLabels: Record<DifferenceType, string> = {
  STATUS_CHANGED: 'Durum kodu değişti',
  MISSING: 'Eksik',
  ADDED: 'Yeni alan',
  CHANGED: 'Değer değişti',
  TYPE_CHANGED: 'Tür değişti',
  BODY_CHANGED: 'Gövde değişti',
}

type Props = {
  regression: RegressionResult
  // Aşağıdakiler verilirse düğmeler görünür (kabul et / sıfırla). Senaryo ve takım adımlarında runId yok:
  // orada yalnızca "sıfırla" sunulur.
  projectId?: number
  testCaseId: number
  environmentId: number
  runId?: number | null
}

// Test sonucundaki regresyon bölümü: durum, mesaj ve referansla farklar tablosu.
export default function RegressionPanel({ regression, projectId, testCaseId, environmentId, runId }: Props) {
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)

  const { can } = useSession()
  // Referansı değiştirmek testin beklentisini değiştirmektir: düzenleme yetkisi ister.
  const canEdit = projectId !== undefined && can('EDIT', projectId)
  const comparable = regression.status === 'PASSED' || regression.status === 'FAILED'
  const canAccept = canEdit && runId != null && comparable && regression.differences.length > 0
  const canReset = canEdit && comparable

  // run: bir backend çağrısı; meşgul durumu ve sonuç/hata mesajı tek yerde yönetilsin.
  async function act(run: () => Promise<unknown>, done: string) {
    setBusy(true)
    setError(null)
    setMessage(null)
    try {
      await run()
      setMessage(done)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  function handleAccept() {
    if (projectId === undefined || runId == null) return
    act(() => acceptRunAsBaseline(projectId, testCaseId, runId),
      'Bu yanıt yeni referans oldu. Sonraki çalıştırmalar bununla karşılaştırılacak.')
  }

  function handleReset() {
    if (projectId === undefined) return
    if (!window.confirm('Bu ortamdaki referans yanıt silinsin mi? Bir sonraki başarılı çalıştırma yeni referans olur.')) return
    act(() => deleteBaseline(projectId, testCaseId, environmentId),
      'Referans silindi. Bir sonraki başarılı çalıştırma yeni referans olacak.')
  }

  return (
    <div className="mb-4">
      <div className="mb-2 flex flex-wrap items-center gap-2">
        <h3 className="text-sm font-semibold">Regresyon</h3>
        <span className={`badge ${statusBadges[regression.status]}`}>{statusLabels[regression.status]}</span>
        <span className="text-sm text-muted">{regression.message}</span>
        {regression.baselineCapturedAt && regression.status !== 'BASELINE_CREATED' && (
          <span className="text-sm text-muted">
            · referans: {new Date(regression.baselineCapturedAt).toLocaleString('tr-TR')}
            {regression.baselineSourceRunId !== null && ` (çalıştırma #${regression.baselineSourceRunId})`}
          </span>
        )}
      </div>

      {regression.differences.length > 0 && (
        <div className="mb-2 overflow-x-auto">
          <table className="table">
            <thead>
              <tr>
                <th scope="col" className="ps-0">Fark</th>
                <th scope="col">Alan</th>
                <th scope="col">Referans</th>
                <th scope="col">Şimdi</th>
              </tr>
            </thead>
            <tbody>
              {regression.differences.map((d, index) => (
                <tr key={index}>
                  <td className={`ps-0 whitespace-nowrap ${d.type === 'ADDED' ? 'text-muted' : 'text-danger'}`}>
                    {differenceLabels[d.type]}
                  </td>
                  <td><code>{d.path}</code></td>
                  <td className="font-mono break-all">{d.expected ?? <span className="text-muted">—</span>}</td>
                  <td className="font-mono break-all">{d.actual ?? <span className="text-muted">—</span>}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {regression.truncated && (
            <p className="text-sm text-muted">Fark sayısı sınırı aşıldı; yalnızca ilk {regression.differences.length} fark gösteriliyor.</p>
          )}
        </div>
      )}

      {(canAccept || canReset) && (
        <div className="flex flex-wrap items-center gap-2">
          {canAccept && (
            <button type="button" className="btn btn-outline-primary btn-sm" disabled={busy} onClick={handleAccept}>
              Bu yanıtı yeni referans yap
            </button>
          )}
          {canReset && (
            <button type="button" className="btn btn-text-danger btn-sm" disabled={busy} onClick={handleReset}>
              Referansı sıfırla
            </button>
          )}
          {message && <span className="text-sm text-success">{message}</span>}
        </div>
      )}
      {error && <div className="alert alert-subtle-danger mt-2" role="alert">{error}</div>}
    </div>
  )
}
