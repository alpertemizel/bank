import { Save, Send } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import type { ApiEndpoint } from '../api/apiSpecs'
import { errorMessage } from '../api/client'
import type { Environment } from '../api/environments'
import { sendExplorerRequest, type ExplorerResponse, type NameValue } from '../api/explorer'
import {
  createTestCase,
  updateTestCase,
  type Assertion,
  type Extraction,
  type TestCase,
  type TestCaseRequest,
  isSafeMethod,
} from '../api/testCases'
import AssertionsEditor from './AssertionsEditor'
import RegressionSettings, { ignorePathsFromText } from './RegressionSettings'
import RetrySettings from './RetrySettings'
import KeyValueEditor from './KeyValueEditor'
import ResponseViewer from './ResponseViewer'
import { refsIn } from './runVariables'

const METHODS = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS']

// Path şablonundaki {paymentId} gibi değişkenlerin adları. Backend'deki PATH_VARIABLE ile aynı kural.
function pathVariables(path: string): string[] {
  // matchAll: düzenli ifadenin (regex) tüm eşleşmelerini verir; m[1] süslü parantezin içi.
  const names = [...path.matchAll(/\{([^{}/]+)\}/g)].map((m) => m[1])
  // Set ile tekrarları at: "/a/{id}/b/{id}" için tek kutu yeter.
  return [...new Set(names)]
}

// Boş satırları (ad girilmemiş) göndermeyelim; editörde "Ekle"ye basılıp boş bırakılmış olabilir.
function filled(rows: NameValue[]): NameValue[] {
  return rows.filter((row) => row.name.trim() !== '')
}

// Explorer'ın neyle açılacağı: endpoint listesindeki "Dene" ya da test listesindeki "Aç". İkisi de yoksa boş istek.
export type ExplorerSeed = {
  endpoint?: ApiEndpoint
  testCase?: TestCase
}

type Props = {
  projectId: number
  environments: Environment[]
  seed?: ExplorerSeed
  // Test kaydedilince/güncellenince çağrılır; sayfa test listesini yeniler.
  onTestCaseSaved: (testCase: TestCase) => void
}

// API Explorer: seçili ortama elle istek gönderir ve yanıtı gösterir (Postman'in basit hali).
//
// İsteği tarayıcı hedef API'ye kendisi atmaz; backend'e gönderir, backend iletir. Neden?
// - Kimlik bilgisi (token/şifre) tarayıcıya hiç gelmez; backend'de çözülüp eklenir.
// - SSRF allowlist'i, süre ve boyut sınırları backend'de uygulanır.
// - Tarayıcının CORS kısıtlaması hedef API'ler için sorun olmaz.
export default function ExplorerSection({ projectId, environments, seed, onTestCaseSaved }: Props) {
  // useState(başlangıç) yalnızca bileşen ilk kurulurken başlangıç değerini kullanır. Sayfa yeni bir seed
  // verdiğinde bileşeni key ile sıfırdan kurduruyor (ProjectDetailPage), böylece alanlar yeni değerlerle dolar.
  const testCase = seed?.testCase
  const endpoint = seed?.endpoint
  const [environmentId, setEnvironmentId] = useState<number | null>(environments[0]?.id ?? null)
  const [method, setMethod] = useState(testCase?.method ?? endpoint?.httpMethod ?? 'GET')
  const [path, setPath] = useState(testCase?.path ?? endpoint?.path ?? '/')
  const [pathParams, setPathParams] = useState<Record<string, string>>(testCase?.pathParams ?? {})
  const [queryParams, setQueryParams] = useState<NameValue[]>(testCase?.queryParams ?? [])
  const [headers, setHeaders] = useState<NameValue[]>(
    testCase?.headers ?? [{ name: 'Accept', value: 'application/json' }],
  )
  const [body, setBody] = useState(testCase?.body ?? '')
  // İsteğin kullandığı değişkenler ({{data.tutar}}, {{steps.login.accessToken}}...): doğrulamaların ƒx kutusunda
  // önerilir. Fonksiyonlar ve hatalı yazımlar önerilmez.
  const requestVariables = [
    ...new Set(
      [...Object.values(pathParams), ...queryParams.map((q) => q.value), ...headers.map((h) => h.value), body]
        .flatMap(refsIn)
        .filter((r) => r.kind !== 'invalid' && r.kind !== 'fn' && r.kind !== 'legacy')
        .map((r) => r.raw),
    ),
  ]

  // Test olarak kaydetme. savedTestId: bu formun bağlı olduğu kayıtlı test (varsa "Güncelle" onu değiştirir).
  const [savedTestId, setSavedTestId] = useState<number | null>(testCase?.id ?? null)
  const [testName, setTestName] = useState(testCase?.name ?? endpoint?.summary ?? '')
  // Beklenen sonuçlar ve çekilecek değişkenler testle birlikte kaydedilir. Yeni testte "durum 200" ile başla.
  const [assertions, setAssertions] = useState<Assertion[]>(
    testCase?.assertions ?? [{ type: 'STATUS', target: null, operator: 'EQUALS', expected: '200' }],
  )
  const [extractions, setExtractions] = useState<Extraction[]>(testCase?.extractions ?? [])
  const [regressionEnabled, setRegressionEnabled] = useState(testCase?.regressionEnabled ?? false)
  const [ignoreText, setIgnoreText] = useState((testCase?.regressionIgnorePaths ?? []).join('\n'))
  const [retryAttempts, setRetryAttempts] = useState(testCase?.retryAttempts ?? 0)
  const apiEndpointId = testCase?.apiEndpointId ?? endpoint?.id ?? null
  const [saving, setSaving] = useState(false)
  const [saveMessage, setSaveMessage] = useState<string | null>(null)
  // Kaydetme hatası kaydet düğmesinin yanında görünür; istek hatası ise yanıtın yerinde.
  const [saveError, setSaveError] = useState<string | null>(null)

  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<ExplorerResponse | null>(null)

  // Seçili ortam listeden silinmiş olabilir; o durumda ilk ortama düş.
  const environment = environments.find((env) => env.id === environmentId) ?? environments[0] ?? null
  const variables = pathVariables(path)
  const bodyAllowed = method !== 'GET' && method !== 'HEAD'

  // Katlanır bölümlerin başlığında gösterilen özetler: kapalıyken de içinde ne olduğu görünsün.
  const queryCount = filled(queryParams).length
  const headerCount = filled(headers).length
  // Varsayılan "Accept: application/json" dışında başlık eklendiyse bölüm açık gelsin.
  const customHeaderCount = filled(headers).filter((h) => h.name.toLowerCase() !== 'accept').length
  const extractionCount = extractions.filter((e) => e.variable.trim() !== '').length
  const testSummary = [
    `${assertions.length} doğrulama`,
    extractionCount > 0 && `${extractionCount} değişken`,
    retryAttempts > 0 && isSafeMethod(method) && `${retryAttempts} tekrar`,
    regressionEnabled && 'regresyon açık',
  ]
    .filter(Boolean)
    .join(' · ')

  // Formdaki istek: hem "Gönder" hem "Kaydet" aynı alanları kullanır.
  function currentRequest() {
    return {
      method,
      path,
      // Yalnızca path'te hâlâ geçen değişkenleri gönder (path değiştiyse eskileri kalmış olabilir).
      pathParams: Object.fromEntries(variables.map((name) => [name, pathParams[name] ?? ''])),
      queryParams: filled(queryParams),
      headers: filled(headers),
      body: bodyAllowed && body !== '' ? body : null,
    }
  }

  async function handleSend(event: FormEvent) {
    event.preventDefault()
    if (environment === null) return
    setSending(true)
    setError(null)
    try {
      const response = await sendExplorerRequest(projectId, { environmentId: environment.id, ...currentRequest() })
      setResult(response)
    } catch (e) {
      setResult(null)
      setError(errorMessage(e))
    } finally {
      setSending(false)
    }
  }

  // asNew: kayıtlı bir test açıkken bile yeni bir test olarak kaydet (kopya).
  async function handleSave(asNew: boolean) {
    setSaving(true)
    setSaveError(null)
    setSaveMessage(null)
    try {
      const request: TestCaseRequest = {
        name: testName,
        description: testCase?.description ?? null,
        apiEndpointId,
        ...currentRequest(),
        assertions,
        // Adı girilmemiş (yarım bırakılmış) satırları gönderme.
        extractions: extractions.filter((e) => e.variable.trim() !== ''),
        regressionEnabled,
        // Kontrol kapatılsa da liste saklanır: yeniden açınca baştan yazmak gerekmesin.
        regressionIgnorePaths: ignorePathsFromText(ignoreText),
        // Method sonradan POST'a çevrildiyse eski seçim gönderilmez (backend reddederdi).
        retryAttempts: isSafeMethod(method) ? retryAttempts : 0,
      }
      const saved =
        savedTestId === null || asNew
          ? await createTestCase(projectId, request)
          : await updateTestCase(projectId, savedTestId, request)
      setSavedTestId(saved.id)
      setSaveMessage(`"${saved.name}" kaydedildi.`)
      onTestCaseSaved(saved)
    } catch (e) {
      setSaveError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  if (environments.length === 0) {
    return (
      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <h2 className="card-title mb-2 text-lg">API Explorer</h2>
          <p className="mb-0 text-muted">İstek göndermek için önce bir ortam ekleyin.</p>
        </div>
      </div>
    )
  }

  return (
    <div className="card mt-6 border-0">
      <div className="card-body p-5">
        <h2 className="card-title mb-4 text-lg">
          API Explorer
          {savedTestId !== null && <span className="ms-2 text-sm font-normal text-muted">— kayıtlı test düzenleniyor</span>}
        </h2>

        <form onSubmit={handleSend}>
          <div className="mb-4 flex flex-wrap items-end gap-3">
            <div className="form-field w-full sm:w-40">
              <label htmlFor="explorerEnv" className="form-label">Ortam</label>
              <select
                id="explorerEnv"
                className="form-select"
                value={environment?.id ?? ''}
                onChange={(e) => setEnvironmentId(Number(e.target.value))}
              >
                {environments.map((env) => (
                  <option key={env.id} value={env.id}>{env.name}</option>
                ))}
              </select>
            </div>
            <div className="form-field w-full sm:w-32">
              <label htmlFor="explorerMethod" className="form-label">Method</label>
              <select
                id="explorerMethod"
                className="form-select font-mono"
                value={method}
                onChange={(e) => setMethod(e.target.value)}
              >
                {METHODS.map((m) => (
                  <option key={m} value={m}>{m}</option>
                ))}
              </select>
            </div>
            <div className="form-field min-w-64 flex-1">
              <label htmlFor="explorerPath" className="form-label">Path</label>
              <div className="input-group">
                {/* Base URL'i yalnızca gösteriyoruz; değiştirilemez. Tam URL'yi backend kurar. */}
                <span className="input-group-text font-mono text-sm">{environment?.baseUrl}</span>
                <input
                  id="explorerPath"
                  className="form-control font-mono"
                  value={path}
                  onChange={(e) => setPath(e.target.value)}
                  placeholder="/payments/{paymentId}"
                  required
                />
              </div>
            </div>
            <button type="submit" className="btn btn-primary inline-flex items-center gap-2" disabled={sending}>
              <Send size={16} /> {sending ? 'Gönderiliyor…' : 'Gönder'}
            </button>
          </div>

          {environment?.credential ? (
            <p className="mb-4 text-sm text-muted">
              Ortamın kimlik bilgisi ({environment.credential.authType}) isteğe otomatik eklenecek.
            </p>
          ) : (
            <p className="mb-4 text-sm text-muted">Bu ortamın kimlik bilgisi yok; istek kimliksiz gider.</p>
          )}

          {variables.length > 0 && (
            <div className="mb-4">
              <h3 className="mb-2 text-sm font-semibold">Path parametreleri</h3>
              <div className="flex flex-wrap gap-3">
                {variables.map((name) => (
                  <div key={name} className="form-field w-full sm:w-64">
                    <label htmlFor={`pathParam-${name}`} className="form-label font-mono">{name}</label>
                    <input
                      id={`pathParam-${name}`}
                      className="form-control form-control-sm font-mono"
                      value={pathParams[name] ?? ''}
                      // { ...eski, [ad]: yeni }: nesnenin kopyasını alıp tek alanını değiştirir.
                      onChange={(e) => setPathParams({ ...pathParams, [name]: e.target.value })}
                      required
                    />
                  </div>
                ))}
              </div>
            </div>
          )}

          {bodyAllowed && (
            <div className="form-field mb-4">
              <label htmlFor="explorerBody" className="form-label">Gövde (Content-Type verilmezse application/json)</label>
              <textarea
                id="explorerBody"
                className="form-control font-mono text-sm"
                rows={6}
                value={body}
                onChange={(e) => setBody(e.target.value)}
                placeholder='{"amount": 100.00, "currency": "TRY"}'
              />
            </div>
          )}

          {/* Seyrek gereken istek ayarları kapalı gelir. <details>: tarayıcının kendi aç-kapa öğesi; kapalıyken
              içindeki alanlar silinmez, yalnızca gizlenir. Doluysa başlıkta sayısı görünür, unutulmasın. */}
          <details className="mb-4 rounded-md border border-subtle" open={queryCount > 0 || customHeaderCount > 0}>
            <summary className="cursor-pointer px-3 py-2 text-sm font-semibold">
              Query parametreleri ve başlıklar
              <span className="ms-2 font-normal text-muted">
                {queryCount} parametre · {headerCount} başlık
              </span>
            </summary>
            <div className="grid gap-6 px-3 pb-3 lg:grid-cols-2">
              <div>
                <h3 className="mb-2 text-sm font-semibold">Query parametreleri</h3>
                <KeyValueEditor rows={queryParams} onChange={setQueryParams} namePlaceholder="ad" valuePlaceholder="değer" />
              </div>
              <div>
                <h3 className="mb-2 text-sm font-semibold">Başlıklar</h3>
                <KeyValueEditor rows={headers} onChange={setHeaders} namePlaceholder="Başlık" valuePlaceholder="değer" />
              </div>
            </div>
          </details>
        </form>

        {/* Yanıt hemen isteğin altında: gönderip sonuca bakmak için aşağı kaydırmak gerekmesin. */}
        {error && <div className="alert alert-subtle-danger mt-4" role="alert">{error}</div>}

        {result && (
          <div className="mt-2 mb-6 border-t border-subtle pt-5">
            <ResponseViewer result={result} />
          </div>
        )}

        {/* Test ayarları kapalı gelir: yalnızca istek atıp bakan kullanıcı bunları görmez. Kayıtlı bir test
            açıldıysa açık gelir, çünkü kullanıcı zaten testi düzenlemeye gelmiştir.
            Kaydetme alanı formun dışında: Enter'a basınca istek gönderilsin, test kaydedilmesin. */}
        <details className="rounded-md border border-subtle" open={testCase !== undefined}>
          <summary className="cursor-pointer px-3 py-2 text-sm font-semibold">
            {savedTestId === null ? 'Test olarak kaydet' : 'Test ayarları'}
            <span className="ms-2 font-normal text-muted">{testSummary}</span>
          </summary>
          <div className="px-3 pb-3">
            <div className="mb-4 border-t border-subtle pt-4">
              <AssertionsEditor
                assertions={assertions}
                extractions={extractions}
                onAssertionsChange={setAssertions}
                onExtractionsChange={setExtractions}
                variables={requestVariables}
              />
            </div>
            <div className="mb-4 border-t border-subtle pt-4">
              <RetrySettings method={method} value={retryAttempts} onChange={setRetryAttempts} />
            </div>
            <div className="mb-4 border-t border-subtle pt-4">
              <RegressionSettings
                enabled={regressionEnabled}
                ignoreText={ignoreText}
                onEnabledChange={setRegressionEnabled}
                onIgnoreTextChange={setIgnoreText}
              />
            </div>
            <div className="flex flex-wrap items-end gap-3">
              <div className="form-field w-full sm:w-80">
                <label htmlFor="testName" className="form-label">Test adı</label>
                <input
                  id="testName"
                  className="form-control"
                  value={testName}
                  onChange={(e) => setTestName(e.target.value)}
                  placeholder="Ödeme sorgula - başarılı"
                  maxLength={200}
                />
              </div>
              <button
                type="button"
                className="btn btn-outline-primary inline-flex items-center gap-2"
                disabled={saving || testName.trim() === ''}
                onClick={() => handleSave(false)}
              >
                <Save size={16} /> {savedTestId === null ? 'Test olarak kaydet' : 'Testi güncelle'}
              </button>
              {savedTestId !== null && (
                <button type="button" className="btn btn-text-primary" disabled={saving || testName.trim() === ''}
                  onClick={() => handleSave(true)}>
                  Yeni test olarak kaydet
                </button>
              )}
              {saveMessage && <span className="text-sm text-success">{saveMessage}</span>}
            </div>
            {saveError && <div className="alert alert-subtle-danger mt-4" role="alert">{saveError}</div>}
          </div>
        </details>
      </div>
    </div>
  )
}
