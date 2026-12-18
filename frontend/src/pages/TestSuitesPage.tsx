import { ArrowDown, ArrowUp, Play, Plus, X } from 'lucide-react'
import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import type { NameValue } from '../api/explorer'
import type { EnvironmentMap } from '../api/scenarios'
import type { TestCase } from '../api/testCases'
import {
  createTestSuite,
  deleteTestSuite,
  listTestSuites,
  startTestSuite,
  updateTestSuite,
  type SuiteRunResponse,
  type TestSuite,
} from '../api/testSuites'
import { resolveEnvironments } from '../components/EnvironmentMapPicker'
import DefaultVariablesEditor from '../components/DefaultVariablesEditor'
import StepProject from '../components/StepProject'
import SuiteRunResult from '../components/SuiteRunResult'
import RunningControls from '../components/RunningControls'
import { missingResultMessage } from '../api/runs'
import { progressText, useBackgroundRun } from '../components/useBackgroundRun'
import TestPicker from '../components/TestPicker'
import { methodBadgeClass } from '../components/methodBadge'
import { useWorkspace } from '../components/useWorkspace'
import {
  dataColumnsIn,
  missingDefaults,
  requiredDefaults,
  stepRefsIn,
  syncRequiredRows,
  toRecord,
  toRows,
} from '../components/runVariables'
import RowEnvironmentSelect from '../components/RowEnvironmentSelect'
import { useSession } from '../session/useSession'

// "/test-suites": test takımları. Birbirinden bağımsız testleri tek tıkla toplu çalıştırır (ör. gece regresyonu).
// Senaryodan farkı: testler arasında değişken aktarılmaz, bir testin kalması diğerlerini durdurmaz.
// Bir takımda farklı API'lerin testleri olabilir; çalıştırırken her proje için bir ortam seçilir.
// Yapı ScenariosPage ile aynı: editingId === null → yeni takım, sayı → o takımı düzenliyor.
export default function TestSuitesPage() {
  const workspace = useWorkspace()
  const { canAll, canAny } = useSession()
  const [suites, setSuites] = useState<TestSuite[]>([])
  const [error, setError] = useState<string | null>(null)

  // Form
  const [formOpen, setFormOpen] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [selectedIds, setSelectedIds] = useState<number[]>([])
  const [defaults, setDefaults] = useState<NameValue[]>([])
  const [saving, setSaving] = useState(false)

  // Çalıştırma: Çalıştır'a basınca doğrudan çalışır. Ortam satırdan seçilir, değişkenler takımın varsayılanlarıdır.
  // environments: takım id → (proje id → ortam id). Seçim yapılmamış projede projenin ilk ortamı kullanılır.
  const [environments, setEnvironments] = useState<Record<number, EnvironmentMap>>({})
  const background = useBackgroundRun()
  const runningId = background.live?.targetId ?? null
  const [lastResults, setLastResults] = useState<Record<number, SuiteRunResponse>>({})
  const [shownResultId, setShownResultId] = useState<number | null>(null)

  const shownResult = shownResultId === null ? null : lastResults[shownResultId] ?? null
  // useMemo: harita yalnızca testler değişince yeniden kurulur; her tuş vuruşunda değil.
  const testCaseById = useMemo(
    () => new Map<number, TestCase>(Object.values(workspace.testsByProject).flat().map((tc) => [tc.id, tc])),
    [workspace.testsByProject],
  )
  const projectNameById = new Map(workspace.projects.map((p) => [p.id, p.name]))
  const hasTests = testCaseById.size > 0

  // Formdaki testlerin dışarıdan istediği değişkenler, kaydetmeden canlı hesaplanır (yeni takımda da).
  // Sırlar (token, şifre) varsayılan olarak kaydedilemez; onlar bu listeye girmez.
  const formTests = selectedIds.map((id) => testCaseById.get(id)).filter((tc): tc is TestCase => tc !== undefined)
  const formInputs = requiredDefaults(formTests, false)
  // Takımda testler bağımsız ve veri seti bağlanamaz: {{data.x}} ve {{steps.adim.x}} kullanan test eklenemez
  // (backend de 400 verir). Bu testler bir senaryoya eklenmeli.
  const formDataRefs = dataColumnsIn(formTests).map((c) => `{{data.${c}}}`)
  const formStepRefs = stepRefsIn(formTests).map((r) => `{{${r}}}`)
  const suiteProblem =
    formDataRefs.length > 0
      ? `Test setlerine veri seti bağlanamaz; şu değişkenleri kullanan testleri bir senaryoya ekleyin: ${formDataRefs.join(', ')}`
      : formStepRefs.length > 0
        ? `Test setinde testler bağımsız çalışır; adım çıktısı kullanan testleri bir senaryoya ekleyin: ${formStepRefs.join(', ')}`
        : null
  const givenDefaults = toRecord(defaults)
  const formMissing = formInputs.filter((name) => givenDefaults[name] === undefined)

  useEffect(() => {
    listTestSuites()
      .then(setSuites)
      .catch((e) => setError(errorMessage(e)))
  }, [])

  // Test eklendikçe istenen değişkenler için boş satır açılır (kullanıcı yalnızca değeri yazar); artık istenmeyen boş satır kalkar.
  const formInputsKey = formInputs.join(',')
  useEffect(() => {
    if (!formOpen) return
    setDefaults((rows) => syncRequiredRows(rows, formInputs))
    // formInputs her çizimde yeni bir dizi; içeriği değişince çalışsın diye anahtarına bağlıyoruz.
  }, [formOpen, formInputsKey])

  async function refresh() {
    setSuites(await listTestSuites())
  }

  function openNew() {
    setEditingId(null)
    setName('')
    setDescription('')
    setSelectedIds([])
    setDefaults([])
    setFormOpen(true)
    setError(null)
  }

  function startEdit(suite: TestSuite) {
    setEditingId(suite.id)
    setName(suite.name)
    setDescription(suite.description ?? '')
    setSelectedIds(suite.testCases.map((t) => t.testCaseId))
    setDefaults(toRows(suite.defaultVariables))
    setFormOpen(true)
    setError(null)
  }

  function closeForm() {
    setFormOpen(false)
    setEditingId(null)
  }

  function moveTest(index: number, direction: -1 | 1) {
    const target = index + direction
    if (target < 0 || target >= selectedIds.length) return
    const next = [...selectedIds]
    ;[next[index], next[target]] = [next[target], next[index]]
    setSelectedIds(next)
  }

  function removeTest(index: number) {
    setSelectedIds(selectedIds.filter((_, i) => i !== index))
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      const body = {
        name,
        description: description.trim() === '' ? null : description,
        testCaseIds: selectedIds,
        defaultVariables: toRecord(defaults),
      }
      if (editingId === null) {
        await createTestSuite(body)
      } else {
        await updateTestSuite(editingId, body)
      }
      closeForm()
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  async function handleDelete(suite: TestSuite) {
    if (!confirm(`"${suite.name}" test seti silinsin mi?`)) return
    try {
      await deleteTestSuite(suite.id)
      if (editingId === suite.id) closeForm()
      if (shownResultId === suite.id) setShownResultId(null)
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  // Çalıştır'a basınca doğrudan çalışır: satırda seçili ortamlar ve takımın varsayılan değişkenleri.
  // Değişken gönderilmez ({}); backend takımın varsayılanlarını kendisi kullanır.
  // Arka planda başlar (Faz 6a); bitene kadar satırda ilerleme ve "İptal" görünür.
  async function handleRun(suite: TestSuite) {
    const chosen = resolveEnvironments(suite.projects, workspace, environments[suite.id] ?? {})
    if (chosen === null) return
    setError(null)
    try {
      const detail = await background.run(suite.id, () => startTestSuite(suite.id, chosen, {}))
      if (detail.kind !== 'SUITE' || detail.result === null) {
        setError(missingResultMessage(detail.summary))
        return
      }
      const result = { ...detail.result, runId: detail.summary.id }
      setLastResults((prev) => ({ ...prev, [suite.id]: result }))
      setShownResultId(suite.id)
    } catch (e) {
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
      <h1 className="mb-1 text-2xl font-bold">Test setleri</h1>
      <p className="text-muted">
        Birbirinden bağımsız testleri tek tıkla toplu çalıştırın: biri kalsa da diğerleri devam eder. Testler
        birbirine değer aktarmaz; sıralı akış için Senaryolar'ı kullanın. Farklı API'lerin testleri aynı sette olabilir.
      </p>

      {(error ?? workspace.error) && (
        <div className="alert alert-subtle-danger mt-4" role="alert">{error ?? workspace.error}</div>
      )}

      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="card-title text-lg">Tüm test setleri</h2>
            {!formOpen && hasTests && canAny('EDIT') && (
              <button className="btn btn-outline-primary btn-sm inline-flex items-center gap-1" onClick={openNew}>
                <Plus size={14} /> Yeni test seti
              </button>
            )}
          </div>

          {formOpen && (
            <form onSubmit={handleSubmit} className="mb-6 rounded-md border border-subtle p-4">
              <div className="mb-4 grid gap-4 sm:grid-cols-2">
                <div className="form-field">
                  <label htmlFor="suiteName" className="form-label">Test seti adı</label>
                  <input
                    id="suiteName"
                    className="form-control"
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    placeholder="Gece regresyonu"
                    maxLength={200}
                    required
                  />
                </div>
                <div className="form-field">
                  <label htmlFor="suiteDescription" className="form-label">Açıklama</label>
                  <input
                    id="suiteDescription"
                    className="form-control"
                    value={description}
                    onChange={(e) => setDescription(e.target.value)}
                    maxLength={2000}
                  />
                </div>
              </div>

              <span className="form-label">Testler (çalışma sırasıyla)</span>
              {selectedIds.length === 0 ? (
                <p className="mb-3 text-sm text-muted">Henüz test yok. Aşağıdan API ve test seçip ekleyin.</p>
              ) : (
                <ol className="mb-3 flex list-none flex-col gap-1 ps-0">
                  {selectedIds.map((id, index) => {
                    const testCase = testCaseById.get(id)
                    return (
                      // Bir test takımda bir kez geçtiği için id tek başına key olabilir.
                      <li key={id} className="flex items-center gap-2 rounded-md bg-subtle px-3 py-1.5">
                        <span className="w-6 text-sm text-muted">{index + 1}.</span>
                        <StepProject name={testCase && projectNameById.get(testCase.projectId)} />
                        {testCase && (
                          <span className={`badge font-mono ${methodBadgeClass(testCase.method)}`}>{testCase.method}</span>
                        )}
                        <span className="font-semibold">{testCase?.name ?? `Test #${id}`}</span>
                        {testCase && <code className="truncate text-sm text-muted">{testCase.path}</code>}
                        <span className="ms-auto flex">
                          <button type="button" className="btn btn-icon btn-sm" onClick={() => moveTest(index, -1)}
                            disabled={index === 0} aria-label="Yukarı taşı">
                            <ArrowUp size={14} />
                          </button>
                          <button type="button" className="btn btn-icon btn-sm" onClick={() => moveTest(index, 1)}
                            disabled={index === selectedIds.length - 1} aria-label="Aşağı taşı">
                            <ArrowDown size={14} />
                          </button>
                          <button type="button" className="btn btn-icon btn-sm" onClick={() => removeTest(index)}
                            aria-label="Testi çıkar">
                            <X size={14} />
                          </button>
                        </span>
                      </li>
                    )
                  })}
                </ol>
              )}

              <div className="mb-4">
                {/* exclude: bir test takımda bir kez olur; eklenmiş olanlar seçim kutusunda görünmez. */}
                <TestPicker
                  workspace={workspace}
                  exclude={selectedIds}
                  allowAddAll
                  onAdd={(ids) => setSelectedIds([...selectedIds, ...ids])}
                />
              </div>

              <DefaultVariablesEditor rows={defaults} onChange={setDefaults} inputVariables={formInputs} />
              {formMissing.length > 0 && (
                <p className="mb-4 text-sm text-danger">
                  Bu değişkenlere değer girin: {formMissing.join(', ')}. Test seti çalıştırılırken değişken sorulmaz,
                  bu değerler kullanılır.
                </p>
              )}
              {suiteProblem && <p className="mb-4 text-sm text-danger">{suiteProblem}</p>}

              <div className="flex gap-2">
                <button type="submit" className="btn btn-primary"
                  disabled={saving || selectedIds.length === 0 || formMissing.length > 0 || suiteProblem !== null}>
                  {saving ? 'Kaydediliyor…' : editingId === null ? 'Test setini kaydet' : 'Kaydet'}
                </button>
                <button type="button" className="btn btn-outline-neutral" onClick={closeForm}>Vazgeç</button>
              </div>
            </form>
          )}

          {suites.length === 0 ? (
            !formOpen && (
              <p className="mb-0 text-muted">
                {workspace.loading
                  ? 'Yükleniyor…'
                  : !hasTests
                    ? "Test seti oluşturmak için önce bir API'de test kaydedin."
                    : 'Henüz test seti yok. Testleri toplu çalıştırmak için "Yeni test seti"ne basın.'}
              </p>
            )
          ) : (
            <div className="overflow-x-auto">
              <table className="table">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Ad</th>
                    <th scope="col">Testler</th>
                    <th scope="col">Son sonuç</th>
                    <th scope="col">Ortam</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {suites.map((suite) => {
                    const last = lastResults[suite.id]
                    const missing = missingDefaults(suite)
                    // Çalıştırmayı engelleyen neden; yoksa null. Düğmenin üzerine gelince görünür.
                    const blocked =
                      resolveEnvironments(suite.projects, workspace, environments[suite.id] ?? {}) === null
                        ? "Ortamı olmayan API var. Önce o API'ye bir ortam ekleyin."
                        : missing.length > 0
                          ? `Varsayılanı olmayan değişken: ${missing.join(', ')}. Düzenle'den girin.`
                          : null
                    return (
                      <tr key={suite.id} className={suite.id === shownResultId ? 'table-active' : undefined}>
                        <td className="ps-0">
                          <div className="font-semibold">{suite.name}</div>
                          {suite.description && <div className="text-sm text-muted">{suite.description}</div>}
                          {/* Hangi projelerin (mikroservislerin) testlerini içerdiği. */}
                          <div className="mt-1 flex flex-wrap gap-1">
                            {suite.projects.map((p) => <StepProject key={p.id} name={p.name} />)}
                          </div>
                        </td>
                        <td className="text-sm text-muted">
                          {suite.testCases.length} test
                          <span className="ms-1">({suite.testCases.map((t) => t.testCaseName).join(', ')})</span>
                        </td>
                        <td className="whitespace-nowrap">
                          {last ? (
                            <button
                              type="button"
                              className={`badge ${last.passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}
                              onClick={() => setShownResultId(suite.id)}
                              title="Sonucu göster"
                            >
                              {last.passed ? 'GEÇTİ' : 'KALDI'} · {last.passedTests}/{last.totalTests}
                            </button>
                          ) : (
                            <span className="text-muted">—</span>
                          )}
                        </td>
                        <td>
                          <RowEnvironmentSelect
                            projects={suite.projects}
                            workspace={workspace}
                            value={environments[suite.id] ?? {}}
                            onChange={(next) => setEnvironments((prev) => ({ ...prev, [suite.id]: next }))}
                          />
                        </td>
                        <td className="pe-0 text-end whitespace-nowrap">
                          {background.live && runningId === suite.id ? (
                            <RunningControls text={progressText(background.live)}
                              cancelRequested={background.live.cancelRequested} onCancel={() => void handleCancel()} />
                          ) : canAll('RUN', suite.projects.map((p) => p.id)) && (
                            <button
                              className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
                              onClick={() => void handleRun(suite)}
                              disabled={runningId !== null || blocked !== null}
                              title={blocked ?? 'Seçili ortamda varsayılan değişkenlerle çalıştırır'}
                            >
                              <Play size={14} /> Çalıştır
                            </button>
                          )}
                          {canAll('EDIT', suite.projects.map((p) => p.id)) && <><button className="btn btn-text-primary btn-sm" onClick={() => startEdit(suite)}>
                            Düzenle
                          </button>
                          <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(suite)}>
                            Sil
                          </button></>}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}

          {shownResult && <SuiteRunResult key={`${shownResult.suiteId}-${shownResult.startedAt}`} result={shownResult} />}
        </div>
      </div>
    </>
  )
}
