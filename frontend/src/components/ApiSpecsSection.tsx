import { useEffect, useRef, useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import {
  deleteApiSpec,
  importApiSpec,
  listApiEndpoints,
  listApiSpecs,
  type ApiEndpoint,
  type ApiSpec,
} from '../api/apiSpecs'

// Proje detay sayfasındaki "API tanımları" bölümü: OpenAPI dosyası yükleme, yüklenenlerin listesi
// ve seçilen tanımın endpoint'leri.
//
// Ayrı bir bileşen (component) olarak yazdık; ProjectDetailPage çok büyümesin.
// Sayfa onu <ApiSpecsSection projectId={...} /> diye kullanır. "props" (burada projectId),
// bir bileşene dışarıdan verilen girdilerdir; Java'daki constructor parametresi gibi düşünebilirsin.
export default function ApiSpecsSection({ projectId }: { projectId: number }) {
  const [specs, setSpecs] = useState<ApiSpec[]>([])
  const [error, setError] = useState<string | null>(null)

  const [file, setFile] = useState<File | null>(null)
  const [uploading, setUploading] = useState(false)
  // useRef: ekrandaki <input type="file"> elemanına doğrudan erişim. Yükleme bitince
  // seçili dosya adını kutudan temizlemek için kullanıyoruz.
  const fileInput = useRef<HTMLInputElement>(null)

  // Endpoint'leri gösterilen spec (null = hiçbiri açık değil).
  const [selectedId, setSelectedId] = useState<number | null>(null)
  // Endpoint'leri, hangi spec'e ait olduklarıyla birlikte tutuyoruz. Böylece başka bir spec
  // seçildiğinde, yenisi gelene kadar eski spec'in endpoint'leri yanlışlıkla gösterilmez.
  const [loadedEndpoints, setLoadedEndpoints] = useState<{ specId: number; items: ApiEndpoint[] } | null>(null)

  useEffect(() => {
    listApiSpecs(projectId)
      .then(setSpecs)
      .catch((e) => setError(errorMessage(e)))
  }, [projectId])

  // Seçilen spec değişince onun endpoint'lerini getir.
  useEffect(() => {
    if (selectedId === null) return
    listApiEndpoints(projectId, selectedId)
      .then((items) => setLoadedEndpoints({ specId: selectedId, items }))
      .catch((e) => setError(errorMessage(e)))
  }, [projectId, selectedId])

  async function handleUpload(event: FormEvent) {
    event.preventDefault()
    if (file === null) return
    setUploading(true)
    try {
      const created = await importApiSpec(projectId, file)
      setSpecs(await listApiSpecs(projectId))
      setSelectedId(created.id) // yeni yüklenenin endpoint'lerini hemen göster
      setFile(null)
      if (fileInput.current) fileInput.current.value = ''
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setUploading(false)
    }
  }

  async function handleDelete(spec: ApiSpec) {
    if (!confirm(`"${spec.title}" API tanımı ve ${spec.endpointCount} endpoint'i silinsin mi?`)) {
      return
    }
    try {
      await deleteApiSpec(projectId, spec.id)
      if (selectedId === spec.id) setSelectedId(null)
      setSpecs(await listApiSpecs(projectId))
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  const selectedSpec = specs.find((s) => s.id === selectedId)
  const endpoints = loadedEndpoints?.specId === selectedId ? loadedEndpoints.items : []

  return (
    <>
      <h3>API tanımları</h3>

      {error && <p className="error" role="alert">{error}</p>}

      <form onSubmit={handleUpload} className="card">
        <label>
          OpenAPI / Swagger dosyası (JSON veya YAML)
          <input
            ref={fileInput}
            type="file"
            accept=".json,.yaml,.yml"
            onChange={(e) => setFile(e.target.files?.[0] ?? null)}
            required
            className="wide"
          />
        </label>
        <button type="submit" disabled={uploading || file === null}>
          {uploading ? 'Yükleniyor…' : 'İçe aktar'}
        </button>
      </form>

      {specs.length === 0 ? (
        <p className="muted">Bu projeye henüz API tanımı yüklenmedi.</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>Başlık</th>
              <th>Sürüm</th>
              <th>Endpoint</th>
              <th>Dosya</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {specs.map((spec) => (
              <tr key={spec.id} className={spec.id === selectedId ? 'editing' : undefined}>
                <td><strong>{spec.title}</strong></td>
                <td>{spec.version ?? '—'}</td>
                <td>{spec.endpointCount}</td>
                <td className="muted">{spec.fileName ?? '—'}</td>
                <td className="actions">
                  <button
                    className="secondary"
                    onClick={() => setSelectedId(spec.id === selectedId ? null : spec.id)}
                  >
                    {spec.id === selectedId ? 'Gizle' : "Endpoint'ler"}
                  </button>
                  <button className="danger" onClick={() => handleDelete(spec)}>Sil</button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {selectedSpec && (
        <>
          <h3>{selectedSpec.title} — endpoint'ler</h3>
          <table>
            <thead>
              <tr>
                <th>Method</th>
                <th>Path</th>
                <th>Açıklama</th>
                <th>Tag</th>
              </tr>
            </thead>
            <tbody>
              {endpoints.map((endpoint) => (
                <tr key={endpoint.id} className={endpoint.deprecated ? 'deprecated' : undefined}>
                  {/* Method'a göre renk: CSS'te .method-GET, .method-POST ... sınıfları var. */}
                  <td><span className={`method method-${endpoint.httpMethod}`}>{endpoint.httpMethod}</span></td>
                  <td>
                    <code>{endpoint.path}</code>
                    {endpoint.deprecated && <span className="muted"> (deprecated)</span>}
                  </td>
                  <td>{endpoint.summary ?? <span className="muted">{endpoint.operationId ?? '—'}</span>}</td>
                  <td className="muted">{endpoint.tag ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </>
  )
}
