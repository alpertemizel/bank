import { Eraser, Play, Plus, TriangleAlert } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { errorMessage } from '../api/client'
import { missingResultMessage } from '../api/runs'
import {
  deleteScenario,
  listScenarios,
  runCounts,
  startScenario,
  type EnvironmentMap,
  type Scenario,
  type ScenarioRunResponse,
} from '../api/scenarios'
import { resolveEnvironments } from '../components/EnvironmentMapPicker'
import RowEnvironmentSelect from '../components/RowEnvironmentSelect'
import RunningControls from '../components/RunningControls'
import ScenarioRunResult from '../components/ScenarioRunResult'
import StepProject from '../components/StepProject'
import { missingDefaults } from '../components/runVariables'
import { progressText, useBackgroundRun } from '../components/useBackgroundRun'
import { useWorkspace } from '../components/useWorkspace'
import { useSession } from '../session/useSession'

// "/scenarios": senaryolar listesi. Bir senaryo testleri sıraya dizip tek seferde çalıştırır; bir adımın yanıtından
// çekilen değer (accessToken, paymentId...) sonraki adımlarda kullanılır, bir adım kalınca senaryo durur. Adımlar
// farklı API'lerden (mikroservislerden) olabilir; çalıştırırken her API için ayrı bir ortam seçilir.
//
// Senaryo oluşturma ve düzenleme tasarımcıda (Faz 7): "/scenarios/yeni" ve "/scenarios/:id" (ScenarioDesignerPage).
// Bu sayfa listeler, çalıştırır (arka planda, iptal edilebilir) ve son sonucu gösterir.
export default function ScenariosPage() {
  const workspace = useWorkspace()
  const { canAll, canAny } = useSession()
  const navigate = useNavigate()
  const [scenarios, setScenarios] = useState<Scenario[]>([])
  const [error, setError] = useState<string | null>(null)

  // Çalıştırma: Çalıştır'a basınca doğrudan çalışır. Ortam satırdan seçilir, değişkenler senaryonun varsayılanlarıdır.
  // environments: senaryo id → (proje id → ortam id). Seçim yapılmamış projede projenin ilk ortamı kullanılır.
  const [environments, setEnvironments] = useState<Record<number, EnvironmentMap>>({})
  // Çalıştırma arka planda sürer (Faz 6a); background.live o an izlenen çalıştırma (ilerleme, iptal).
  const background = useBackgroundRun()
  const runningId = background.live?.targetId ?? null
  const [lastResults, setLastResults] = useState<Record<number, ScenarioRunResponse>>({})
  const [shownResultId, setShownResultId] = useState<number | null>(null)

  const shownResult = shownResultId === null ? null : lastResults[shownResultId] ?? null
  const hasTests = Object.values(workspace.testsByProject).some((tests) => tests.length > 0)

  useEffect(() => {
    listScenarios()
      .then(setScenarios)
      .catch((e) => setError(errorMessage(e)))
  }, [])

  async function refresh() {
    setScenarios(await listScenarios())
  }

  async function handleDelete(scenario: Scenario) {
    if (!confirm(`"${scenario.name}" senaryosu silinsin mi?`)) return
    try {
      await deleteScenario(scenario.id)
      if (shownResultId === scenario.id) setShownResultId(null)
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  // Çalıştır'a basınca doğrudan çalışır: satırda seçili ortamlar ve senaryonun varsayılan değişkenleri.
  // Değişken gönderilmez ({}); backend senaryonun varsayılanlarını kendisi kullanır.
  // Çalıştırma arka planda başlar; bitene kadar satırda ilerleme ve "İptal" düğmesi görünür. İptal edilen çalıştırmanın
  // o ana kadarki sonucu da gösterilir (kalan adımlar "atlandı", durma nedeni üstte).
  async function handleRun(scenario: Scenario) {
    const chosen = resolveEnvironments(scenario.projects, workspace, environments[scenario.id] ?? {})
    if (chosen === null) return
    setError(null)
    try {
      const detail = await background.run(scenario.id, () => startScenario(scenario.id, chosen, {}))
      if (detail.kind !== 'SCENARIO' || detail.result === null) {
        setError(missingResultMessage(detail.summary))
        return
      }
      // Geçmişe yazılan sonuçta runId yok; ekrandaki bağlantılar için kaydın numarasını ekliyoruz.
      const result = { ...detail.result, runId: detail.summary.id }
      setLastResults((prev) => ({ ...prev, [scenario.id]: result }))
      setShownResultId(scenario.id)
    } catch (e) {
      // Sayfadan çıkılınca izleme durur (AbortError); çalıştırma sunucuda sürer, hata gösterilmez.
      if (e instanceof DOMException && e.name === 'AbortError') return
      setError(errorMessage(e))
    }
  }

  async function handleCancel() {
    try {
      await background.cancel()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <>
      <h1 className="mb-1 text-2xl font-bold">Senaryolar</h1>
      <p className="text-muted">
        Testleri sırayla, birbirine bağlı adımlar olarak çalıştırın: bir adımın çıktısı sonraki adımın girdisi olur,
        bir adım kalınca senaryo durur. Adımlar farklı API'lerden olabilir; aralarına bekleme, formülle değişken
        hesaplama, koşul ve "koşul sağlanana kadar tekrarla" eklenebilir. Temizlik adımları (
        <Eraser size={12} className="inline" aria-hidden />) senaryo nasıl biterse bitsin en sonda çalışır.
      </p>

      {(error ?? workspace.error) && (
        <div className="alert alert-subtle-danger mt-4" role="alert">{error ?? workspace.error}</div>
      )}

      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="card-title text-lg">Tüm senaryolar</h2>
            {hasTests && canAny('EDIT') && (
              <Link to="/scenarios/yeni" className="btn btn-outline-primary btn-sm inline-flex items-center gap-1">
                <Plus size={14} /> Yeni senaryo
              </Link>
            )}
          </div>

          {scenarios.length === 0 ? (
            <p className="mb-0 text-muted">
              {workspace.loading
                ? 'Yükleniyor…'
                : !hasTests
                  ? "Senaryo oluşturmak için önce bir API'de test kaydedin."
                  : 'Henüz senaryo yok. Testleri sıraya dizmek için "Yeni senaryo"ya basın.'}
            </p>
          ) : (
            <div className="overflow-x-auto">
              <table className="table">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Ad</th>
                    <th scope="col">Adımlar</th>
                    <th scope="col">Son sonuç</th>
                    <th scope="col">Ortam</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {scenarios.map((scenario) => {
                    const last = lastResults[scenario.id]
                    const missing = missingDefaults(scenario)
                    // Çalıştırmayı engelleyen neden; yoksa null. Düğmenin üzerine gelince görünür.
                    const blocked =
                      resolveEnvironments(scenario.projects, workspace, environments[scenario.id] ?? {}) === null
                        ? "Ortamı olmayan API var. Önce o API'ye bir ortam ekleyin."
                        : missing.length > 0
                          ? `Varsayılanı olmayan değişken: ${missing.join(', ')}. Düzenle'den girin.`
                          : scenario.dataset?.rowCount === 0
                            ? `'${scenario.dataset.name}' veri seti boş. Veri setleri sayfasından satır ekleyin.`
                            : null
                    const counts = last ? runCounts(last) : null
                    return (
                      <tr key={scenario.id} className={scenario.id === shownResultId ? 'table-active' : undefined}>
                        <td className="ps-0">
                          <div className="font-semibold">{scenario.name}</div>
                          {scenario.description && <div className="text-sm text-muted">{scenario.description}</div>}
                          {/* Hangi projelerin (mikroservislerin) testlerini içerdiği. */}
                          <div className="mt-1 flex flex-wrap gap-1">
                            {scenario.projects.map((p) => <StepProject key={p.id} name={p.name} />)}
                          </div>
                          {scenario.dataset && (
                            <div className="mt-1 text-sm text-muted">
                              Veri seti: {scenario.dataset.name} · {scenario.dataset.rowCount} iterasyon
                            </div>
                          )}
                        </td>
                        <td className="text-sm text-muted">
                          {scenario.steps.filter((s) => s.phase !== 'CLEANUP').map((s) => s.displayName).join(' → ')}
                          {scenario.steps.some((s) => s.phase === 'CLEANUP') && (
                            <div className="mt-1 inline-flex items-center gap-1 text-xs">
                              <Eraser size={12} aria-hidden /> Temizlik:{' '}
                              {scenario.steps.filter((s) => s.phase === 'CLEANUP').map((s) => s.displayName).join(', ')}
                            </div>
                          )}
                        </td>
                        <td className="whitespace-nowrap">
                          {last && counts ? (
                            <button
                              type="button"
                              className={`badge ${last.passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}
                              onClick={() => setShownResultId(scenario.id)}
                              title="Sonucu göster"
                            >
                              {last.passed ? 'GEÇTİ' : 'KALDI'} · {counts.passed}/{counts.total}
                              {last.iterations && ' iterasyon'}
                            </button>
                          ) : (
                            <span className="text-muted">—</span>
                          )}
                          {last?.cleanupWarning && (
                            <span className="ms-1 text-warning" title={last.cleanupWarning}>
                              <TriangleAlert size={14} className="inline" aria-label="Temizlik tamamlanamadı" />
                            </span>
                          )}
                        </td>
                        <td>
                          <RowEnvironmentSelect
                            projects={scenario.projects}
                            workspace={workspace}
                            value={environments[scenario.id] ?? {}}
                            onChange={(next) => setEnvironments((prev) => ({ ...prev, [scenario.id]: next }))}
                          />
                        </td>
                        <td className="pe-0 text-end whitespace-nowrap">
                          {background.live && runningId === scenario.id ? (
                            <RunningControls text={progressText(background.live)}
                              cancelRequested={background.live.cancelRequested} onCancel={() => void handleCancel()} />
                          ) : canAll('RUN', scenario.projects.map((p) => p.id)) && (
                            <button
                              className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
                              onClick={() => void handleRun(scenario)}
                              disabled={runningId !== null || blocked !== null}
                              title={blocked ?? 'Seçili ortamda varsayılan değişkenlerle çalıştırır'}
                            >
                              <Play size={14} /> Çalıştır
                            </button>
                          )}
                          <button className="btn btn-text-primary btn-sm" onClick={() => navigate(`/scenarios/${scenario.id}`)}>
                            {canAll('EDIT', scenario.projects.map((p) => p.id)) ? 'Düzenle' : 'Görüntüle'}
                          </button>
                          {canAll('EDIT', scenario.projects.map((p) => p.id)) && (
                            <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(scenario)}>
                              Sil
                            </button>
                          )}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}

          {/* key: başka senaryonun sonucuna geçince açık adım bilgisi sıfırlansın. */}
          {shownResult && (
            <ScenarioRunResult key={`${shownResult.scenarioId}-${shownResult.startedAt}`} result={shownResult} />
          )}
        </div>
      </div>
    </>
  )
}
