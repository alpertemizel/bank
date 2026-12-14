import { RefreshCw } from 'lucide-react'
import { useEffect, useState } from 'react'
import { errorMessage } from '../api/client'
import { getRun, listRuns, type RunDetail, type RunKind, type RunPage } from '../api/runs'
import ScenarioRunResult from './ScenarioRunResult'
import SuiteRunResult from './SuiteRunResult'
import TestRunResult from './TestRunResult'

type Props = {
  projectId: number
  // Sayfadaki bir çalıştırma bitince artar; liste kendini yeniler (bkz. ProjectDetailPage).
  refreshKey: number
}

const kindLabels: Record<RunKind, string> = {
  TEST: 'Test',
  SCENARIO: 'Senaryo',
  SUITE: 'Takım',
}

// Çalıştırma geçmişi: projede yapılan tüm test/senaryo/takım çalıştırmaları, en yeni önce.
// Bir satıra tıklanınca o çalıştırmanın sonucu, çalıştırma anındaki görünümüyle aynen açılır.
export default function RunHistorySection({ projectId, refreshKey }: Props) {
  const [kind, setKind] = useState<RunKind | null>(null)
  const [page, setPage] = useState(0)
  const [data, setData] = useState<RunPage | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)
  const [detail, setDetail] = useState<RunDetail | null>(null)
  // Manuel "Yenile" düğmesi için: arttıkça liste tekrar yüklenir.
  const [reloadCount, setReloadCount] = useState(0)

  // Filtre, sayfa ya da dışarıdan gelen refreshKey değişince listeyi yükle.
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
  }, [projectId, page, kind, refreshKey, reloadCount])

  function changeKind(next: RunKind | null) {
    setKind(next)
    setPage(0)
  }

  async function openDetail(id: number) {
    if (detail?.summary.id === id) {
      setDetail(null)
      return
    }
    try {
      setDetail(await getRun(projectId, id))
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="card mt-6 border-0">
      <div className="card-body p-5">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2 className="card-title text-lg">Çalıştırma geçmişi</h2>
          <div className="flex items-center gap-2">
            <select
              aria-label="Tür"
              className="form-select form-select-sm w-auto"
              value={kind ?? ''}
              onChange={(e) => changeKind(e.target.value === '' ? null : (e.target.value as RunKind))}
            >
              <option value="">Tümü</option>
              {(Object.keys(kindLabels) as RunKind[]).map((k) => (
                <option key={k} value={k}>{kindLabels[k]}</option>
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
            {kind === null ? 'Henüz çalıştırma yok. Bir test, senaryo ya da takım çalıştırınca burada görünür.' : 'Bu türde çalıştırma yok.'}
          </p>
        ) : (
          <>
            <div className="overflow-x-auto">
              <table className="table whitespace-nowrap">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Zaman</th>
                    <th scope="col">Tür</th>
                    <th scope="col">Ad</th>
                    <th scope="col">Ortam</th>
                    <th scope="col">Sonuç</th>
                    <th scope="col" className="text-end">Süre</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {data.items.map((run) => (
                    <tr key={run.id} className={detail?.summary.id === run.id ? 'table-active' : undefined}>
                      <td className="ps-0 text-muted">{new Date(run.startedAt).toLocaleString('tr-TR')}</td>
                      <td>
                        {kindLabels[run.kind]}
                        {run.trigger === 'SCHEDULE' && (
                          <span className="badge badge-subtle-info ms-2" title="Zamanlayıcı başlattı">zamanlanmış</span>
                        )}
                      </td>
                      <td className="font-semibold">{run.targetName}</td>
                      <td>{run.environmentName}</td>
                      <td>
                        <span className={`badge ${run.passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}>
                          {run.passed ? 'GEÇTİ' : 'KALDI'}
                        </span>
                        {run.kind !== 'TEST' && (
                          <span className="ms-2 text-sm text-muted">{run.passedCount}/{run.totalCount}</span>
                        )}
                      </td>
                      <td className="text-end text-muted">{run.durationMs} ms</td>
                      <td className="pe-0 text-end">
                        <button className="btn btn-text-primary btn-sm" onClick={() => void openDetail(run.id)}>
                          {detail?.summary.id === run.id ? 'Kapat' : 'Ayrıntı'}
                        </button>
                      </td>
                    </tr>
                  ))}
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

        {/* key: başka bir kayıt açılınca sonuç bileşeni sıfırdan kurulsun (açık adım/test seçimi taşınmasın). */}
        {detail?.kind === 'TEST' && (
          <TestRunResult key={detail.summary.id} result={detail.result} projectId={projectId} runId={detail.summary.id} />
        )}
        {detail?.kind === 'SCENARIO' && <ScenarioRunResult key={detail.summary.id} result={detail.result} projectId={projectId} />}
        {detail?.kind === 'SUITE' && <SuiteRunResult key={detail.summary.id} result={detail.result} projectId={projectId} />}
      </div>
    </div>
  )
}
