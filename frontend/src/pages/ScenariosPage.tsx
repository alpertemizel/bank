import { ArrowDown, ArrowUp, Play, Plus, X } from 'lucide-react'
import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import { listDatasets, type DatasetSummary } from '../api/datasets'
import type { NameValue } from '../api/explorer'
import {
  createScenario,
  deleteScenario,
  listScenarios,
  runCounts,
  runScenario,
  updateScenario,
  type EnvironmentMap,
  type Scenario,
  type ScenarioRunResponse,
} from '../api/scenarios'
import type { TestCase } from '../api/testCases'
import { resolveEnvironments } from '../components/EnvironmentMapPicker'
import DefaultVariablesEditor from '../components/DefaultVariablesEditor'
import ScenarioRunResult from '../components/ScenarioRunResult'
import StepProject from '../components/StepProject'
import TestPicker from '../components/TestPicker'
import { methodBadgeClass } from '../components/methodBadge'
import { useWorkspace } from '../components/useWorkspace'
import {
  dataColumnsIn,
  keyFromName,
  missingDefaults,
  NAME_PATTERN,
  requiredDefaults,
  stepRefProblems,
  syncRequiredRows,
  toRecord,
  toRows,
  uniqueKey,
} from '../components/runVariables'
import RowEnvironmentSelect from '../components/RowEnvironmentSelect'

// "/scenarios": senaryolar. Testleri sıraya dizip tek seferde çalıştırır. Bir adımın yanıtından çekilen
// değişken (accessToken, paymentId...) sonraki adımlarda {{ad}} ile kullanılır. Bir adım kalırsa senaryo durur.
//
// Adımlar farklı API'lerden (mikroservislerden) olabilir: ör. Auth'tan token al → PayHub'da ödeme yap.
// Çalıştırırken senaryodaki her proje için ayrı bir ortam seçilir.
//
// Senaryoya bir veri seti bağlanabilir: o zaman senaryo veri setinin her satırı için bir kez çalışır (iterasyon) ve
// adımlar satırın değerlerini {{data.sutunAdi}} ile kullanır.
//
// Form tek: editingId === null → yeni senaryo, sayı → o senaryoyu düzenliyor.
//
// Her adımın bir ANAHTARI var ("login", "pay"): sonraki adımlar o adımın yanıttan çektiklerini
// {{steps.login.accessToken}} ile kullanır. Anahtar test eklenince testin adından önerilir, değiştirilebilir.

// Formdaki bir adım: hangi test ve anahtarı.
type FormStep = { testCaseId: number; key: string }

export default function ScenariosPage() {
  const workspace = useWorkspace()
  const [scenarios, setScenarios] = useState<Scenario[]>([])
  const [datasets, setDatasets] = useState<DatasetSummary[]>([])
  const [error, setError] = useState<string | null>(null)

  // Form
  const [formOpen, setFormOpen] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [steps, setSteps] = useState<FormStep[]>([])
  const [defaults, setDefaults] = useState<NameValue[]>([])
  const [datasetId, setDatasetId] = useState<number | null>(null)
  const [saving, setSaving] = useState(false)

  // Çalıştırma: Çalıştır'a basınca doğrudan çalışır. Ortam satırdan seçilir, değişkenler senaryonun varsayılanlarıdır.
  // environments: senaryo id → (proje id → ortam id). Seçim yapılmamış projede projenin ilk ortamı kullanılır.
  const [environments, setEnvironments] = useState<Record<number, EnvironmentMap>>({})
  const [runningId, setRunningId] = useState<number | null>(null)
  const [lastResults, setLastResults] = useState<Record<number, ScenarioRunResponse>>({})
  const [shownResultId, setShownResultId] = useState<number | null>(null)

  const shownResult = shownResultId === null ? null : lastResults[shownResultId] ?? null

  // Testi id'sinden bulmak için: tüm projelerin testlerini tek bir Map'te topluyoruz (Java'daki HashMap gibi).
  // useMemo: harita yalnızca testler değişince yeniden kurulur; her tuş vuruşunda değil.
  const testCaseById = useMemo(
    () => new Map<number, TestCase>(Object.values(workspace.testsByProject).flat().map((tc) => [tc.id, tc])),
    [workspace.testsByProject],
  )
  const projectNameById = new Map(workspace.projects.map((p) => [p.id, p.name]))
  const hasTests = testCaseById.size > 0

  // Adımların dışarıdan istediği değişkenler, kaydetmeden canlı hesaplanır (yeni senaryoda da). Önceki bir adımın
  // yanıttan çektiği değişken (petId, accessToken...) istenmez. Sırlar varsayılan olarak kaydedilemez, listeye girmez.
  const formSteps = steps.map((s) => testCaseById.get(s.testCaseId)).filter((tc): tc is TestCase => tc !== undefined)
  const formInputs = requiredDefaults(formSteps, true)

  // Adım anahtarlarının ve {{steps.anahtar.x}} başvurularının sorunları, adım başına. Backend de aynı kuralları
  // denetler (400); burada yazarken gösteriyoruz.
  const keyCounts = new Map<string, number>()
  steps.forEach((s) => keyCounts.set(s.key.toLowerCase(), (keyCounts.get(s.key.toLowerCase()) ?? 0) + 1))
  const refProblems = stepRefProblems(
    steps.flatMap((s) => {
      const testCase = testCaseById.get(s.testCaseId)
      return testCase ? [{ key: s.key, testCase }] : []
    }),
  )
  const stepProblems = steps.map((s, i) => {
    const problems: string[] = []
    if (!NAME_PATTERN.test(s.key)) {
      problems.push('Anahtar harf ya da _ ile başlamalı; yalnızca İngilizce harf, rakam ve _ içermeli.')
    } else if ((keyCounts.get(s.key.toLowerCase()) ?? 0) > 1) {
      problems.push('Bu anahtar başka bir adımda da var.')
    }
    return [...problems, ...(refProblems[i] ?? [])]
  })
  const hasStepProblems = stepProblems.some((p) => p.length > 0)

  // Yeni eklenen testlere anahtar: testin adından, senaryoda olmayan bir anahtar ("tokenAl", "tokenAl2").
  function addSteps(ids: number[]) {
    const next = [...steps]
    for (const id of ids) {
      const base = keyFromName(testCaseById.get(id)?.name ?? 'step')
      next.push({ testCaseId: id, key: uniqueKey(base, next.map((s) => s.key)) })
    }
    setSteps(next)
  }

  function setStepKey(index: number, key: string) {
    setSteps(steps.map((s, i) => (i === index ? { ...s, key } : s)))
  }
  const givenDefaults = toRecord(defaults)
  const formMissing = formInputs.filter((name) => givenDefaults[name] === undefined)

  // Adımların {{data.x}} ile kullandığı sütunlar ve seçili veri setinde bulunmayanlar. Backend de aynısını denetler;
  // burada kaydetmeden önce gösteriyoruz.
  const formDataColumns = dataColumnsIn(formSteps)
  const formDataset = datasets.find((d) => d.id === datasetId) ?? null
  const formMissingColumns = formDataset ? formDataColumns.filter((c) => !formDataset.columns.includes(c)) : []
  const datasetProblem =
    formDataColumns.length > 0 && formDataset === null
      ? 'Adımlar veri seti değişkeni kullanıyor; bir veri seti seçin.'
      : formMissingColumns.length > 0
        ? `Seçili veri setinde şu sütunlar yok: ${formMissingColumns.join(', ')}.`
        : null

  useEffect(() => {
    listScenarios()
      .then(setScenarios)
      .catch((e) => setError(errorMessage(e)))
    listDatasets()
      .then(setDatasets)
      .catch((e) => setError(errorMessage(e)))
  }, [])

  // Adım eklendikçe istenen değişkenler için boş satır açılır (kullanıcı yalnızca değeri yazar); artık istenmeyen boş satır kalkar.
  // formInputs her çizimde yeni bir dizi; içeriği değişince çalışsın diye metin anahtarına bağlıyoruz.
  const formInputsKey = formInputs.join(',')
  useEffect(() => {
    if (!formOpen) return
    setDefaults((rows) => syncRequiredRows(rows, formInputs))
  }, [formOpen, formInputsKey])

  async function refresh() {
    setScenarios(await listScenarios())
  }

  function openNew() {
    setEditingId(null)
    setName('')
    setDescription('')
    setSteps([])
    setDefaults([])
    setDatasetId(null)
    setFormOpen(true)
    setError(null)
  }

  function startEdit(scenario: Scenario) {
    setEditingId(scenario.id)
    setName(scenario.name)
    setDescription(scenario.description ?? '')
    setSteps(scenario.steps.map((s) => ({ testCaseId: s.testCaseId, key: s.key })))
    setDefaults(toRows(scenario.defaultVariables))
    setDatasetId(scenario.dataset?.id ?? null)
    setFormOpen(true)
    setError(null)
  }

  function closeForm() {
    setFormOpen(false)
    setEditingId(null)
  }

  // Adımı bir yukarı (-1) ya da aşağı (+1) taşır: iki komşu elemanın yerini değiştirir.
  function moveStep(index: number, direction: -1 | 1) {
    const target = index + direction
    if (target < 0 || target >= steps.length) return
    const next = [...steps]
    ;[next[index], next[target]] = [next[target], next[index]]
    setSteps(next)
  }

  function removeStep(index: number) {
    setSteps(steps.filter((_, i) => i !== index))
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      const body = {
        name,
        description: description.trim() === '' ? null : description,
        steps,
        defaultVariables: toRecord(defaults),
        // Gönderilmezse (null) bağlı veri seti kaldırılır; düzenlerken seçili olanı geri yolluyoruz.
        datasetId,
      }
      if (editingId === null) {
        await createScenario(body)
      } else {
        await updateScenario(editingId, body)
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

  async function handleDelete(scenario: Scenario) {
    if (!confirm(`"${scenario.name}" senaryosu silinsin mi?`)) return
    try {
      await deleteScenario(scenario.id)
      if (editingId === scenario.id) closeForm()
      if (shownResultId === scenario.id) setShownResultId(null)
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  // Çalıştır'a basınca doğrudan çalışır: satırda seçili ortamlar ve senaryonun varsayılan değişkenleri.
  // Değişken gönderilmez ({}); backend senaryonun varsayılanlarını kendisi kullanır.
  async function handleRun(scenario: Scenario) {
    const chosen = resolveEnvironments(scenario.projects, workspace, environments[scenario.id] ?? {})
    if (chosen === null) return
    setRunningId(scenario.id)
    setError(null)
    try {
      const result = await runScenario(scenario.id, chosen, {})
      setLastResults((prev) => ({ ...prev, [scenario.id]: result }))
      setShownResultId(scenario.id)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setRunningId(null)
    }
  }

  return (
    <>
      <h1 className="mb-1 text-2xl font-bold">Senaryolar</h1>
      <p className="text-muted">
        Testleri sırayla, birbirine bağlı adımlar olarak çalıştırın: bir adımda çekilen değişken sonraki adımlarda{' '}
        <code>{'{{steps.adimAnahtari.ad}}'}</code> (ya da kısaca <code>{'{{ad}}'}</code>) ile kullanılır, bir adım kalınca
        senaryo durur. Adımlar farklı API'lerden olabilir.
      </p>

      {(error ?? workspace.error) && (
        <div className="alert alert-subtle-danger mt-4" role="alert">{error ?? workspace.error}</div>
      )}

      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="card-title text-lg">Tüm senaryolar</h2>
            {!formOpen && hasTests && (
              <button className="btn btn-outline-primary btn-sm inline-flex items-center gap-1" onClick={openNew}>
                <Plus size={14} /> Yeni senaryo
              </button>
            )}
          </div>

          {formOpen && (
            <form onSubmit={handleSubmit} className="mb-6 rounded-md border border-subtle p-4">
              <div className="mb-4 grid gap-4 sm:grid-cols-2">
                <div className="form-field">
                  <label htmlFor="scenarioName" className="form-label">Senaryo adı</label>
                  <input
                    id="scenarioName"
                    className="form-control"
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    placeholder="Ödeme yaşam döngüsü"
                    maxLength={200}
                    required
                  />
                </div>
                <div className="form-field">
                  <label htmlFor="scenarioDescription" className="form-label">Açıklama</label>
                  <input
                    id="scenarioDescription"
                    className="form-control"
                    value={description}
                    onChange={(e) => setDescription(e.target.value)}
                    maxLength={2000}
                  />
                </div>
              </div>

              <span className="form-label">Adımlar (çalışma sırasıyla)</span>
              {steps.length === 0 ? (
                <p className="mb-3 text-sm text-muted">Henüz adım yok. Aşağıdan API ve test seçip ekleyin.</p>
              ) : (
                <ol className="mb-3 flex list-none flex-col gap-1 ps-0">
                  {steps.map((step, index) => {
                    const testCase = testCaseById.get(step.testCaseId)
                    // Bu adımın sonraki adımlara verdiği değerler: testin yanıttan çektiği değişkenler.
                    const outputs = testCase?.extractions.map((e) => `{{steps.${step.key}.${e.variable}}}`) ?? []
                    const problems = stepProblems[index]
                    return (
                      // Aynı test iki kez adım olabilir; bu yüzden key'de sıra numarası da var.
                      <li key={`${index}-${step.testCaseId}`} className="rounded-md bg-subtle px-3 py-1.5">
                        <div className="flex items-center gap-2">
                          <span className="w-6 text-sm text-muted">{index + 1}.</span>
                          <input
                            className={`form-control form-control-sm w-36 font-mono ${problems.length > 0 && !NAME_PATTERN.test(step.key) ? 'is-invalid' : ''}`}
                            value={step.key}
                            onChange={(e) => setStepKey(index, e.target.value.trim())}
                            maxLength={64}
                            aria-label={`${index + 1}. adımın anahtarı`}
                            title="Adım anahtarı: sonraki adımlar bu adımın çektiklerini {{steps.anahtar.degisken}} ile kullanır"
                          />
                          <StepProject name={testCase && projectNameById.get(testCase.projectId)} />
                          {testCase && (
                            <span className={`badge font-mono ${methodBadgeClass(testCase.method)}`}>{testCase.method}</span>
                          )}
                          <span className="font-semibold">{testCase?.name ?? `Test #${step.testCaseId}`}</span>
                          {testCase && <code className="truncate text-sm text-muted">{testCase.path}</code>}
                          <span className="ms-auto flex">
                            <button type="button" className="btn btn-icon btn-sm" onClick={() => moveStep(index, -1)}
                              disabled={index === 0} aria-label="Yukarı taşı">
                              <ArrowUp size={14} />
                            </button>
                            <button type="button" className="btn btn-icon btn-sm" onClick={() => moveStep(index, 1)}
                              disabled={index === steps.length - 1} aria-label="Aşağı taşı">
                              <ArrowDown size={14} />
                            </button>
                            <button type="button" className="btn btn-icon btn-sm" onClick={() => removeStep(index)}
                              aria-label="Adımı çıkar">
                              <X size={14} />
                            </button>
                          </span>
                        </div>
                        {outputs.length > 0 && (
                          <div className="ms-8 mt-1 text-xs text-muted">
                            Sonraki adımlarda: <code>{outputs.join('  ')}</code>
                          </div>
                        )}
                        {problems.map((p) => (
                          <div key={p} className="ms-8 mt-1 text-sm text-danger">{p}</div>
                        ))}
                      </li>
                    )
                  })}
                </ol>
              )}

              <div className="mb-4">
                <TestPicker workspace={workspace} onAdd={addSteps} />
              </div>

              <DefaultVariablesEditor rows={defaults} onChange={setDefaults} inputVariables={formInputs} />
              {formMissing.length > 0 && (
                <p className="mb-4 text-sm text-danger">
                  Bu değişkenlere değer girin: {formMissing.join(', ')}. Senaryo çalıştırılırken değişken sorulmaz,
                  bu değerler kullanılır.
                </p>
              )}

              <div className="form-field mb-4">
                <label htmlFor="scenarioDataset" className="form-label">Veri seti (isteğe bağlı)</label>
                <select
                  id="scenarioDataset"
                  className="form-select sm:w-1/2"
                  value={datasetId ?? ''}
                  // <select>'in değeri hep metindir: "" → veri seti yok, diğerleri sayıya çevrilir.
                  onChange={(e) => setDatasetId(e.target.value === '' ? null : Number(e.target.value))}
                >
                  <option value="">Veri seti yok (bir kez çalışır)</option>
                  {datasets.map((d) => (
                    <option key={d.id} value={d.id}>
                      {d.name} · {d.rowCount} satır
                    </option>
                  ))}
                </select>
                <p className="mt-1 mb-0 text-sm text-muted">
                  {formDataset
                    ? `Senaryo her satır için bir kez çalışır (${formDataset.rowCount} iterasyon). Sütunlar: ${formDataset.columns.map((c) => `{{data.${c}}}`).join(', ')}`
                    : 'Seçilirse senaryo veri setinin her satırıyla ayrı ayrı çalışır; adımlar değerleri {{data.sutunAdi}} ile kullanır.'}
                </p>
                {formDataColumns.length > 0 && (
                  <p className="mt-1 mb-0 text-sm text-muted">
                    Adımların kullandığı sütunlar: {formDataColumns.join(', ')}
                  </p>
                )}
                {datasetProblem && <p className="mt-1 mb-0 text-sm text-danger">{datasetProblem}</p>}
              </div>

              <div className="flex gap-2">
                <button type="submit" className="btn btn-primary"
                  disabled={saving || steps.length === 0 || formMissing.length > 0 || datasetProblem !== null || hasStepProblems}>
                  {saving ? 'Kaydediliyor…' : editingId === null ? 'Senaryoyu kaydet' : 'Kaydet'}
                </button>
                <button type="button" className="btn btn-outline-neutral" onClick={closeForm}>Vazgeç</button>
              </div>
            </form>
          )}

          {scenarios.length === 0 ? (
            !formOpen && (
              <p className="mb-0 text-muted">
                {workspace.loading
                  ? 'Yükleniyor…'
                  : !hasTests
                    ? "Senaryo oluşturmak için önce bir API'de test kaydedin."
                    : 'Henüz senaryo yok. Testleri sıraya dizmek için "Yeni senaryo"ya basın.'}
              </p>
            )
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
                          {scenario.steps.map((s) => s.testCaseName).join(' → ')}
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
                          <button
                            className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
                            onClick={() => void handleRun(scenario)}
                            disabled={runningId !== null || blocked !== null}
                            title={blocked ?? 'Seçili ortamda varsayılan değişkenlerle çalıştırır'}
                          >
                            <Play size={14} /> {runningId === scenario.id ? 'Çalışıyor…' : 'Çalıştır'}
                          </button>
                          <button className="btn btn-text-primary btn-sm" onClick={() => startEdit(scenario)}>
                            Düzenle
                          </button>
                          <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(scenario)}>
                            Sil
                          </button>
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
