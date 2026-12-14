import { ArrowDown, ArrowUp, Play, Plus, X } from 'lucide-react'
import { useEffect, useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import type { Environment } from '../api/environments'
import type { NameValue } from '../api/explorer'
import type { TestCase } from '../api/testCases'
import {
  createTestSuite,
  deleteTestSuite,
  listTestSuites,
  runTestSuite,
  updateTestSuite,
  type SuiteRunResponse,
  type TestSuite,
} from '../api/testSuites'
import KeyValueEditor from './KeyValueEditor'
import SuiteRunResult from './SuiteRunResult'
import { methodBadgeClass } from './methodBadge'

type Props = {
  projectId: number
  environments: Environment[]
  // Takıma eklenebilecek testler (sayfadaki liste).
  testCases: TestCase[]
  // Bir çalıştırma bitince (geçmiş listesi yenilensin diye).
  onRan: () => void
}

// Test takımları: birbirinden bağımsız testleri tek tıkla toplu çalıştırma (ör. regresyon taraması).
// Senaryodan farkı: testler arasında değişken aktarılmaz, bir testin kalması diğerlerini durdurmaz.
// Yapı ScenariosSection ile aynı: editingId === null → yeni takım, sayı → o takımı düzenliyor.
export default function TestSuitesSection({ projectId, environments, testCases, onRan }: Props) {
  const [suites, setSuites] = useState<TestSuite[]>([])
  const [error, setError] = useState<string | null>(null)

  // Form
  const [formOpen, setFormOpen] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [selectedIds, setSelectedIds] = useState<number[]>([])
  const [testToAdd, setTestToAdd] = useState<number | null>(null)
  const [saving, setSaving] = useState(false)

  // Çalıştırma
  const [environmentId, setEnvironmentId] = useState<number | null>(null)
  const [variables, setVariables] = useState<NameValue[]>([])
  const [runningId, setRunningId] = useState<number | null>(null)
  const [lastResults, setLastResults] = useState<Record<number, SuiteRunResponse>>({})
  const [shownResultId, setShownResultId] = useState<number | null>(null)

  const environment = environments.find((env) => env.id === environmentId) ?? environments[0] ?? null
  const shownResult = shownResultId === null ? null : lastResults[shownResultId] ?? null
  const testCaseById = new Map(testCases.map((tc) => [tc.id, tc]))
  // Bir test takımda bir kez olabilir: seçim kutusunda yalnızca henüz eklenmemişler görünsün.
  const available = testCases.filter((tc) => !selectedIds.includes(tc.id))
  const addId = available.some((tc) => tc.id === testToAdd) ? testToAdd : available[0]?.id ?? null

  useEffect(() => {
    listTestSuites(projectId)
      .then(setSuites)
      .catch((e) => setError(errorMessage(e)))
  }, [projectId, testCases])

  async function refresh() {
    setSuites(await listTestSuites(projectId))
  }

  function openNew() {
    setEditingId(null)
    setName('')
    setDescription('')
    setSelectedIds([])
    setFormOpen(true)
    setError(null)
  }

  function startEdit(suite: TestSuite) {
    setEditingId(suite.id)
    setName(suite.name)
    setDescription(suite.description ?? '')
    setSelectedIds(suite.testCases.map((t) => t.testCaseId))
    setFormOpen(true)
    setError(null)
  }

  function closeForm() {
    setFormOpen(false)
    setEditingId(null)
  }

  function addTest() {
    if (addId !== null) setSelectedIds([...selectedIds, addId])
  }

  function addAll() {
    setSelectedIds([...selectedIds, ...available.map((tc) => tc.id)])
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
      const body = { name, description: description.trim() === '' ? null : description, testCaseIds: selectedIds }
      if (editingId === null) {
        await createTestSuite(projectId, body)
      } else {
        await updateTestSuite(projectId, editingId, body)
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
    if (!confirm(`"${suite.name}" takımı silinsin mi?`)) return
    try {
      await deleteTestSuite(projectId, suite.id)
      if (editingId === suite.id) closeForm()
      if (shownResultId === suite.id) setShownResultId(null)
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function handleRun(suite: TestSuite) {
    if (environment === null) return
    setRunningId(suite.id)
    setError(null)
    try {
      const values = Object.fromEntries(
        variables.filter((v) => v.name.trim() !== '').map((v) => [v.name.trim(), v.value]),
      )
      const result = await runTestSuite(projectId, suite.id, environment.id, values)
      setLastResults((prev) => ({ ...prev, [suite.id]: result }))
      setShownResultId(suite.id)
      onRan()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setRunningId(null)
    }
  }

  return (
    <div className="card mt-6 border-0">
      <div className="card-body p-5">
        <div className="mb-4 flex items-center justify-between">
          <h2 className="card-title text-lg">Test takımları</h2>
          {!formOpen && testCases.length > 0 && (
            <button className="btn btn-outline-primary btn-sm inline-flex items-center gap-1" onClick={openNew}>
              <Plus size={14} /> Yeni takım
            </button>
          )}
        </div>

        {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

        {formOpen && (
          <form onSubmit={handleSubmit} className="mb-6 rounded-md border border-subtle p-4">
            <div className="mb-4 grid gap-4 sm:grid-cols-2">
              <div className="form-field">
                <label htmlFor="suiteName" className="form-label">Takım adı</label>
                <input
                  id="suiteName"
                  className="form-control"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Hesap uç noktaları"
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
              <p className="mb-3 text-sm text-muted">Henüz test yok. Aşağıdan test seçip ekleyin.</p>
            ) : (
              <ol className="mb-3 flex list-none flex-col gap-1 ps-0">
                {selectedIds.map((id, index) => {
                  const testCase = testCaseById.get(id)
                  return (
                    // Bir test bir kez geçtiği için id tek başına key olabilir.
                    <li key={id} className="flex items-center gap-2 rounded-md bg-subtle px-3 py-1.5">
                      <span className="w-6 text-sm text-muted">{index + 1}.</span>
                      {testCase && (
                        <span className={`badge font-mono ${methodBadgeClass(testCase.method)}`}>{testCase.method}</span>
                      )}
                      <span className="font-semibold">{testCase?.name ?? `Test #${id}`}</span>
                      {testCase && <code className="text-sm text-muted">{testCase.path}</code>}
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

            {available.length > 0 && (
              <div className="mb-4 flex flex-wrap items-center gap-2">
                <select
                  className="form-select form-select-sm w-auto"
                  value={addId ?? ''}
                  onChange={(e) => setTestToAdd(Number(e.target.value))}
                  aria-label="Eklenecek test"
                >
                  {available.map((tc) => (
                    <option key={tc.id} value={tc.id}>{tc.method} · {tc.name}</option>
                  ))}
                </select>
                <button type="button" className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1" onClick={addTest}>
                  <Plus size={14} /> Test ekle
                </button>
                <button type="button" className="btn btn-text-primary btn-sm" onClick={addAll}>
                  Kalan {available.length} testi ekle
                </button>
              </div>
            )}

            <div className="flex gap-2">
              <button type="submit" className="btn btn-primary" disabled={saving || selectedIds.length === 0}>
                {saving ? 'Kaydediliyor…' : editingId === null ? 'Takımı kaydet' : 'Kaydet'}
              </button>
              <button type="button" className="btn btn-outline-neutral" onClick={closeForm}>Vazgeç</button>
            </div>
          </form>
        )}

        {suites.length === 0 ? (
          !formOpen && (
            <p className="mb-0 text-muted">
              {testCases.length === 0
                ? 'Takım oluşturmak için önce test kaydedin.'
                : 'Henüz takım yok. Testleri toplu çalıştırmak için "Yeni takım"a basın.'}
            </p>
          )
        ) : (
          <>
            {environments.length === 0 ? (
              <p className="mb-4 text-sm text-muted">Takımları çalıştırmak için önce bir ortam ekleyin.</p>
            ) : (
              <div className="mb-4 grid gap-6 lg:grid-cols-[12rem_1fr]">
                <div className="form-field">
                  <label htmlFor="suiteRunEnv" className="form-label">Çalıştırılacak ortam</label>
                  <select
                    id="suiteRunEnv"
                    className="form-select"
                    value={environment?.id ?? ''}
                    onChange={(e) => setEnvironmentId(Number(e.target.value))}
                  >
                    {environments.map((env) => (
                      <option key={env.id} value={env.id}>{env.name}</option>
                    ))}
                  </select>
                </div>
                <div>
                  <span className="form-label">Değişkenler (her teste ayrı ayrı verilir)</span>
                  <KeyValueEditor rows={variables} onChange={setVariables} namePlaceholder="ad" valuePlaceholder="değer" />
                </div>
              </div>
            )}

            <div className="overflow-x-auto">
              <table className="table">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Ad</th>
                    <th scope="col">Testler</th>
                    <th scope="col">Son sonuç</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {suites.map((suite) => {
                    const last = lastResults[suite.id]
                    return (
                      <tr key={suite.id} className={suite.id === shownResultId ? 'table-active' : undefined}>
                        <td className="ps-0">
                          <div className="font-semibold">{suite.name}</div>
                          {suite.description && <div className="text-sm text-muted">{suite.description}</div>}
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
                              {last.passed ? 'GEÇTİ' : 'KALDI'} · {last.passedTests}/{last.totalTests} · {last.environmentName}
                            </button>
                          ) : (
                            <span className="text-muted">—</span>
                          )}
                        </td>
                        <td className="pe-0 text-end whitespace-nowrap">
                          <button
                            className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
                            onClick={() => handleRun(suite)}
                            disabled={environment === null || runningId !== null}
                          >
                            <Play size={14} /> {runningId === suite.id ? 'Çalışıyor…' : 'Çalıştır'}
                          </button>
                          <button className="btn btn-text-primary btn-sm" onClick={() => startEdit(suite)}>
                            Düzenle
                          </button>
                          <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(suite)}>
                            Sil
                          </button>
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          </>
        )}

        {shownResult && <SuiteRunResult key={`${shownResult.suiteId}-${shownResult.startedAt}`} result={shownResult} projectId={projectId} />}
      </div>
    </div>
  )
}
