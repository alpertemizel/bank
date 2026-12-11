import { Send } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import type { Environment } from '../api/environments'
import { sendExplorerRequest, type ExplorerResponse, type NameValue } from '../api/explorer'
import KeyValueEditor from './KeyValueEditor'
import { methodBadgeClass } from './methodBadge'

const METHODS = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS']

// Path şablonundaki {paymentId} gibi değişkenlerin adları. Backend'deki PATH_VARIABLE ile aynı kural.
function pathVariables(path: string): string[] {
  // matchAll: düzenli ifadenin (regex) tüm eşleşmelerini verir; m[1] süslü parantezin içi.
  const names = [...path.matchAll(/\{([^{}/]+)\}/g)].map((m) => m[1])
  // Set ile tekrarları at: "/a/{id}/b/{id}" için tek kutu yeter.
  return [...new Set(names)]
}

// Hedef API'nin durum koduna göre rozet rengi: 2xx yeşil, 3xx mavi, 4xx sarı, 5xx kırmızı.
function statusBadgeClass(status: number): string {
  if (status < 300) return 'badge-subtle-success'
  if (status < 400) return 'badge-subtle-info'
  if (status < 500) return 'badge-subtle-warning'
  return 'badge-subtle-danger'
}

// JSON ise girintili (okunaklı) hale getir; değilse olduğu gibi bırak.
function prettyBody(response: ExplorerResponse): string {
  const body = response.body ?? ''
  if (response.bodyTruncated || !response.contentType?.toLowerCase().includes('json')) return body
  try {
    return JSON.stringify(JSON.parse(body), null, 2)
  } catch {
    return body
  }
}

function formatSize(bytes: number): string {
  return bytes < 1024 ? `${bytes} B` : `${(bytes / 1024).toFixed(1)} KB`
}

// Boş satırları (ad girilmemiş) göndermeyelim; editörde "Ekle"ye basılıp boş bırakılmış olabilir.
function filled(rows: NameValue[]): NameValue[] {
  return rows.filter((row) => row.name.trim() !== '')
}

type Props = {
  projectId: number
  environments: Environment[]
  // "Dene" ile gelen endpoint'in method ve path'i. Yoksa boş bir istekle başlar.
  initialMethod?: string
  initialPath?: string
}

type ResultTab = 'body' | 'headers' | 'request'

// API Explorer: seçili ortama elle istek gönderir ve yanıtı gösterir (Postman'in basit hali).
//
// İsteği tarayıcı hedef API'ye kendisi atmaz; backend'e gönderir, backend iletir. Neden?
// - Kimlik bilgisi (token/şifre) tarayıcıya hiç gelmez; backend'de çözülüp eklenir.
// - SSRF allowlist'i, süre ve boyut sınırları backend'de uygulanır.
// - Tarayıcının CORS kısıtlaması hedef API'ler için sorun olmaz.
export default function ExplorerSection({ projectId, environments, initialMethod, initialPath }: Props) {
  const [environmentId, setEnvironmentId] = useState<number | null>(environments[0]?.id ?? null)
  const [method, setMethod] = useState(initialMethod ?? 'GET')
  const [path, setPath] = useState(initialPath ?? '/')
  const [pathParams, setPathParams] = useState<Record<string, string>>({})
  const [queryParams, setQueryParams] = useState<NameValue[]>([])
  const [headers, setHeaders] = useState<NameValue[]>([{ name: 'Accept', value: 'application/json' }])
  const [body, setBody] = useState('')

  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<ExplorerResponse | null>(null)
  const [tab, setTab] = useState<ResultTab>('body')

  // Seçili ortam listeden silinmiş olabilir; o durumda ilk ortama düş.
  const environment = environments.find((env) => env.id === environmentId) ?? environments[0] ?? null
  const variables = pathVariables(path)
  const bodyAllowed = method !== 'GET' && method !== 'HEAD'

  async function handleSend(event: FormEvent) {
    event.preventDefault()
    if (environment === null) return
    setSending(true)
    setError(null)
    try {
      const response = await sendExplorerRequest(projectId, {
        environmentId: environment.id,
        method,
        path,
        // Yalnızca path'te hâlâ geçen değişkenleri gönder (path değiştiyse eskileri kalmış olabilir).
        pathParams: Object.fromEntries(variables.map((name) => [name, pathParams[name] ?? ''])),
        queryParams: filled(queryParams),
        headers: filled(headers),
        body: bodyAllowed && body !== '' ? body : null,
      })
      setResult(response)
    } catch (e) {
      setResult(null)
      setError(errorMessage(e))
    } finally {
      setSending(false)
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
        <h2 className="card-title mb-4 text-lg">API Explorer</h2>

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

          <div className="mb-4 grid gap-6 lg:grid-cols-2">
            <div>
              <h3 className="mb-2 text-sm font-semibold">Query parametreleri</h3>
              <KeyValueEditor rows={queryParams} onChange={setQueryParams} namePlaceholder="ad" valuePlaceholder="değer" />
            </div>
            <div>
              <h3 className="mb-2 text-sm font-semibold">Başlıklar</h3>
              <KeyValueEditor rows={headers} onChange={setHeaders} namePlaceholder="Başlık" valuePlaceholder="değer" />
            </div>
          </div>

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
        </form>

        {error && <div className="alert alert-subtle-danger mt-2" role="alert">{error}</div>}

        {result && (
          <div className="mt-6 border-t border-subtle pt-5">
            <div className="mb-3 flex flex-wrap items-center gap-3">
              <span className={`badge font-mono ${statusBadgeClass(result.status)}`}>
                {result.status} {result.reason}
              </span>
              <span className="text-sm text-muted">{result.durationMs} ms</span>
              <span className="text-sm text-muted">{formatSize(result.bodySize)}</span>
              <span className={`badge font-mono ${methodBadgeClass(result.method)}`}>{result.method}</span>
              <code className="text-sm break-all">{result.url}</code>
            </div>

            {result.bodyTruncated && (
              <div className="alert alert-subtle-warning mb-3" role="alert">
                Yanıt boyut sınırını aştı; yalnızca ilk {formatSize(result.bodySize)} gösteriliyor.
              </div>
            )}

            <ul className="nav nav-underline mb-3">
              {(
                [
                  ['body', 'Gövde'],
                  ['headers', `Yanıt başlıkları (${result.headers.length})`],
                  ['request', 'Gönderilen başlıklar'],
                ] as const
              ).map(([key, label]) => (
                <li key={key} className="nav-item">
                  <button
                    type="button"
                    className={`nav-link ${tab === key ? 'active' : ''}`}
                    onClick={() => setTab(key)}
                  >
                    {label}
                  </button>
                </li>
              ))}
            </ul>

            {tab === 'body' &&
              (result.binaryBody ? (
                <p className="text-muted">İkili içerik ({result.contentType}), gösterilmiyor.</p>
              ) : result.body === '' || result.body === null ? (
                <p className="text-muted">Gövde boş.</p>
              ) : (
                <pre className="max-h-[32rem] overflow-auto rounded bg-gray-50 p-4 text-sm dark:bg-gray-900">
                  {prettyBody(result)}
                </pre>
              ))}
            {tab === 'headers' && <HeaderTable headers={result.headers} />}
            {tab === 'request' && <HeaderTable headers={result.requestHeaders} />}
          </div>
        )}
      </div>
    </div>
  )
}

// Aynı dosyada küçük yardımcı bileşen: yalnızca burada kullanılıyor.
function HeaderTable({ headers }: { headers: NameValue[] }) {
  if (headers.length === 0) {
    return <p className="text-muted">Başlık yok.</p>
  }
  return (
    <div className="overflow-x-auto">
      <table className="table">
        <tbody>
          {headers.map((header, index) => (
            <tr key={index}>
              <td className="ps-0 font-mono font-semibold whitespace-nowrap">{header.name}</td>
              <td className="font-mono break-all">{header.value}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
