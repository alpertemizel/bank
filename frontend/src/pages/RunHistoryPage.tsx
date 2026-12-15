import { RefreshCw } from 'lucide-react'
import { useEffect, useState } from 'react'
import { useSearchParams } from 'react-router'
import { errorMessage } from '../api/client'
import { listProjects, type Project } from '../api/projects'
import { getRun, listRuns, type RunDetail, type RunKind, type RunPage } from '../api/runs'
import ScenarioRunResult from '../components/ScenarioRunResult'
import StepProject from '../components/StepProject'
import SuiteRunResult from '../components/SuiteRunResult'
import TestRunResult from '../components/TestRunResult'

const kindLabels: Record<RunKind, string> = {
  TEST: 'Test',
  SCENARIO: 'Senaryo',
  SUITE: 'Test seti',
}

// "/runs": çalıştırma geçmişi. Tüm API'lerin test/senaryo/takım çalıştırmaları, en yeni önce.
// Proje filtresi seçilirse yalnızca o projeye dokunan çalıştırmalar (çok projeli senaryolar dahil) görünür.
// Bir satıra tıklanınca o çalıştırmanın sonucu, çalıştırma anındaki görünümüyle aynen açılır.
export default function RunHistoryPage() {
  // Proje filtresi adreste: /runs?projectId=3. Böylece başka sayfadan "bu projenin geçmişi"ne link verilebilir
  // ve sayfa yenilenince filtre kaybolmaz. useSearchParams: adresin "?..." kısmını okur/yazar.
  const [searchParams, setSearchParams] = useSearchParams()
  const projectIdParam = searchParams.get('projectId')
  const projectId = projectIdParam === null ? null : Number(projectIdParam)
  const [projects, setProjects] = useState<Project[]>([])
  const [kind, setKind] = useState<RunKind | null>(null)
  const [page, setPage] = useState(0)
  const [data, setData] = useState<RunPage | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)
  const [detail, setDetail] = useState<RunDetail | null>(null)
  // Manuel "Yenile" düğmesi için: arttıkça liste tekrar yüklenir.
  const [reloadCount, setReloadCount] = useState(0)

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

  useEffect(() => {
    listProjects()
      .then(setProjects)
      .catch(() => {}) // filtre listesi olmadan da geçmiş görünür
  }, [])

  const projectNameById = new Map(projects.map((p) => [p.id, p.name]))

  function changeKind(next: RunKind | null) {
    setKind(next)
    setPage(0)
  }

  function changeProject(next: number | null) {
    setSearchParams(next === null ? {} : { projectId: String(next) })
    setPage(0)
    setDetail(null)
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

  return (
    <>
      <h1 className="mb-1 text-2xl font-bold">Çalıştırma geçmişi</h1>
      <p className="text-muted">Test, senaryo ve test seti çalıştırmaları; elle başlatılanlar ve zamanlanmış olanlar.</p>
      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <h2 className="card-title text-lg">Çalıştırmalar</h2>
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
              {kind === null ? 'Henüz çalıştırma yok. Bir test, senaryo ya da test seti çalıştırınca burada görünür.' : 'Bu türde çalıştırma yok.'}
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
                      <th scope="col">API</th>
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
                        <td>
                          <div className="flex flex-wrap gap-1">
                            {run.projectIds.map((id) => <StepProject key={id} name={projectNameById.get(id) ?? `#${id}`} />)}
                          </div>
                        </td>
                        <td className="max-w-xs truncate" title={run.environmentName}>{run.environmentName}</td>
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
            <TestRunResult
              key={detail.summary.id}
              result={detail.result}
              projectId={detail.result.projectId ?? detail.summary.projectIds[0]}
              runId={detail.summary.id}
            />
          )}
          {detail?.kind === 'SCENARIO' && (
            <ScenarioRunResult key={detail.summary.id} result={detail.result} fallbackProjectId={singleProject(detail)} />
          )}
          {detail?.kind === 'SUITE' && (
            <SuiteRunResult key={detail.summary.id} result={detail.result} fallbackProjectId={singleProject(detail)} />
          )}
        </div>
      </div>
    </>
  )
}

// Eski (tek projeli) kayıtlarda adımların projesi yazılı değil; kayıt tek projeye aitse o proje kullanılır.
function singleProject(detail: RunDetail): number | undefined {
  return detail.summary.projectIds.length === 1 ? detail.summary.projectIds[0] : undefined
}
