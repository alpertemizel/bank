import { Play } from 'lucide-react'
import { useState } from 'react'
import { errorMessage } from '../api/client'
import type { Environment } from '../api/environments'
import type { NameValue } from '../api/explorer'
import { deleteTestCase, runTestCase, type TestCase, type TestRunResponse } from '../api/testCases'
import KeyValueEditor from './KeyValueEditor'
import { testInputs, toRecord } from './runVariables'
import TestRunResult from './TestRunResult'
import { resultBadge } from './runStatus'
import { methodBadgeClass } from './methodBadge'
import { useSession } from '../session/useSession'

type Props = {
  projectId: number
  environments: Environment[]
  // Liste sayfada tutuluyor (ProjectDetailPage): Explorer'da kaydedilen test buraya da yansısın diye.
  testCases: TestCase[]
  onOpen: (testCase: TestCase) => void
  onChanged: () => Promise<void>
}

// Projenin kayıtlı testleri. Yeni test API Explorer'daki "Test olarak kaydet" ile eklenir;
// "Aç" testi Explorer'a yükler (istek, doğrulamalar ve değişkenler orada düzenlenir),
// "Çalıştır" testi seçili ortamda çalıştırıp doğrulama sonuçlarını gösterir.
export default function TestCasesSection({ projectId, environments, testCases, onOpen, onChanged }: Props) {
  const { can } = useSession()
  const [error, setError] = useState<string | null>(null)
  const [environmentId, setEnvironmentId] = useState<number | null>(null)
  // Testlerdeki {{değişken}} yerlerine konacak değerler. Ör. customerId = CUST-001 (sentetik veri).
  const [variables, setVariables] = useState<NameValue[]>([])
  // Hangi test çalışıyor (düğmeyi kilitlemek için) ve her testin son sonucu (listede rozet olarak).
  const [runningId, setRunningId] = useState<number | null>(null)
  const [lastResults, setLastResults] = useState<Record<number, TestRunResponse>>({})
  const [shownResultId, setShownResultId] = useState<number | null>(null)

  const environment = environments.find((env) => env.id === environmentId) ?? environments[0] ?? null
  const shownResult = shownResultId === null ? null : lastResults[shownResultId] ?? null

  // Bu test için istenip Değişkenler alanında değeri girilmemiş olanlar.
  function missingFor(testCase: TestCase): string[] {
    const given = toRecord(variables)
    return testInputs(testCase).filter((name) => given[name] === undefined)
  }

  async function handleRun(testCase: TestCase) {
    if (environment === null) return
    // Eksik değişkenle istek göndermek anlamsız: {{petId}} boş kalır ve test sebebi belirsiz biçimde kalır.
    // Göndermek yerine nedenini söylüyor ve eksik adlar için Değişkenler alanına boş satır açıyoruz.
    const missing = missingFor(testCase)
    if (missing.length > 0) {
      setError(
        `"${testCase.name}" testi şu değişkenleri bekliyor: ${missing.join(', ')}. Bu değerler başka bir testin ` +
          `yanıtından geliyorsa testi bir senaryo içinde çalıştırın; tek başına denemek için Değişkenler alanına değer girin.`,
      )
      // Satırı zaten olan (değeri boş) adlar için yeni satır açma; yalnızca hiç olmayanları ekle.
      const existing = new Set(variables.map((v) => v.name.trim()))
      const added = missing.filter((name) => !existing.has(name)).map((name) => ({ name, value: '' }))
      setVariables([...variables, ...added])
      return
    }
    setRunningId(testCase.id)
    setError(null)
    try {
      const values = toRecord(variables)
      const result = await runTestCase(projectId, testCase.id, environment.id, values)
      // Fonksiyon biçimli güncelleme (prev => ...): en güncel state'in üzerine ekler.
      setLastResults((prev) => ({ ...prev, [testCase.id]: result }))
      setShownResultId(testCase.id)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setRunningId(null)
    }
  }

  async function handleDelete(testCase: TestCase) {
    if (!confirm(`"${testCase.name}" testi silinsin mi?`)) {
      return
    }
    try {
      await deleteTestCase(projectId, testCase.id)
      if (shownResultId === testCase.id) setShownResultId(null)
      await onChanged()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="card mt-6 border-0">
      <div className="card-body p-5">
        <h2 className="card-title mb-4 text-lg">Testler</h2>

        {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

        {testCases.length === 0 ? (
          <p className="mb-0 text-muted">
            Henüz test yok. API Explorer'da bir istek hazırlayıp "Test olarak kaydet"e basın.
          </p>
        ) : (
          <>
            {!can('RUN', projectId) ? null : environments.length === 0 ? (
              <p className="mb-4 text-sm text-muted">Testleri çalıştırmak için önce bir ortam ekleyin.</p>
            ) : (
              <div className="mb-4 grid gap-6 lg:grid-cols-[12rem_1fr]">
                <div className="form-field">
                  <label htmlFor="runEnv" className="form-label">Çalıştırılacak ortam</label>
                  <select
                    id="runEnv"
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
                  <span className="form-label">Değişkenler</span>
                  <KeyValueEditor rows={variables} onChange={setVariables} namePlaceholder="ad" valuePlaceholder="değer" />
                </div>
              </div>
            )}

            <div className="overflow-x-auto">
              <table className="table whitespace-nowrap">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Ad</th>
                    <th scope="col">İstek</th>
                    <th scope="col">Doğrulama</th>
                    <th scope="col">Son sonuç</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {testCases.map((testCase) => {
                    const last = lastResults[testCase.id]
                    const needed = testInputs(testCase)
                    return (
                      <tr key={testCase.id} className={testCase.id === shownResultId ? 'table-active' : undefined}>
                        <td className="ps-0 font-semibold">
                          {testCase.name}
                          {testCase.regressionEnabled && (
                            <span className="badge badge-subtle-info ms-2 font-normal" title="Yanıt referansla karşılaştırılıyor">regresyon</span>
                          )}
                          {needed.length > 0 && (
                            <span
                              className="badge badge-subtle-warning ms-2 font-normal"
                              title="Başka bir testin ürettiği değeri kullanıyor: senaryoda çalıştırın ya da Değişkenler'e girin"
                            >
                              {needed.join(', ')} gerekli
                            </span>
                          )}
                        </td>
                        <td>
                          <span className={`badge me-2 font-mono ${methodBadgeClass(testCase.method)}`}>{testCase.method}</span>
                          <code>{testCase.path}</code>
                        </td>
                        <td className="text-muted">{testCase.assertions.length}</td>
                        <td>
                          {last ? (
                            <button
                              type="button"
                              className={`badge ${resultBadge(last).className}`}
                              onClick={() => setShownResultId(testCase.id)}
                              title="Sonucu göster"
                            >
                              {resultBadge(last).label} · {last.environmentName}
                            </button>
                          ) : (
                            <span className="text-muted">—</span>
                          )}
                        </td>
                        <td className="pe-0 text-end">
                          {can('RUN', projectId) && <button
                            className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
                            onClick={() => handleRun(testCase)}
                            disabled={environment === null || runningId !== null}
                          >
                            <Play size={14} /> {runningId === testCase.id ? 'Çalışıyor…' : 'Çalıştır'}
                          </button>}
                          {can('EDIT', projectId) && <><button className="btn btn-text-primary btn-sm" onClick={() => onOpen(testCase)}>
                            Aç
                          </button>
                          <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(testCase)}>
                            Sil
                          </button></>}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          </>
        )}

        {shownResult && <TestRunResult key={shownResult.runId ?? shownResult.startedAt} result={shownResult} projectId={projectId} />}
      </div>
    </div>
  )
}
