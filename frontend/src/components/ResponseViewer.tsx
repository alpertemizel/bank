import { useState } from 'react'
import type { ExplorerResponse, NameValue } from '../api/explorer'
import { methodBadgeClass } from './methodBadge'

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

type ResultTab = 'body' | 'headers' | 'request'

// Gönderilen isteğin ve alınan yanıtın gösterimi: durum, süre, boyut, URL ve sekmeler (gövde, başlıklar).
// API Explorer ve test çalıştırma sonucu aynı görünümü kullanır.
export default function ResponseViewer({ result }: { result: ExplorerResponse }) {
  const [tab, setTab] = useState<ResultTab>('body')

  return (
    <div>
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
