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
import { methodBadgeClass } from './methodBadge'
import { useSession } from '../session/useSession'

// Proje detay sayfasındaki "API tanımları" bölümü: OpenAPI dosyası yükleme, yüklenenlerin listesi
// ve seçilen tanımın endpoint'leri.
//
// Ayrı bir bileşen (component) olarak yazdık; ProjectDetailPage çok büyümesin.
// Sayfa onu <ApiSpecsSection projectId={...} /> diye kullanır. "props" (burada projectId),
// bir bileşene dışarıdan verilen girdilerdir; Java'daki constructor parametresi gibi düşünebilirsin.
//
// onTryEndpoint: bir endpoint'in "Dene" düğmesine basılınca çağrılır; sayfa onu API Explorer'a aktarır.
// Fonksiyonu prop olarak almak, bu bileşenin Explorer'ı tanımasına gerek bırakmaz.
export default function ApiSpecsSection({
  projectId,
  onTryEndpoint,
}: {
  projectId: number
  onTryEndpoint: (endpoint: ApiEndpoint) => void
}) {
  const canEdit = useSession().can('EDIT', projectId)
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
      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <h2 className="card-title mb-4 text-lg">API tanımları</h2>

          {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

          {canEdit && <form onSubmit={handleUpload} className="mb-6 flex flex-wrap items-end gap-4">
            <div className="form-field w-full sm:w-96">
              <label htmlFor="specFile" className="form-label">OpenAPI / Swagger dosyası (JSON veya YAML)</label>
              <input
                id="specFile"
                ref={fileInput}
                type="file"
                className="form-control"
                accept=".json,.yaml,.yml"
                onChange={(e) => setFile(e.target.files?.[0] ?? null)}
                required
              />
            </div>
            <button type="submit" className="btn btn-primary" disabled={uploading || file === null}>
              {uploading ? 'Yükleniyor…' : 'İçe aktar'}
            </button>
          </form>}

          {specs.length === 0 ? (
            <p className="mb-0 text-muted">Bu API'ye henüz OpenAPI tanımı yüklenmedi.</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="table whitespace-nowrap">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Başlık</th>
                    <th scope="col">Sürüm</th>
                    <th scope="col">Endpoint</th>
                    <th scope="col">Dosya</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {specs.map((spec) => (
                    <tr key={spec.id} className={spec.id === selectedId ? 'table-active' : undefined}>
                      <td className="ps-0 font-semibold">{spec.title}</td>
                      <td>{spec.version ?? '—'}</td>
                      <td>{spec.endpointCount}</td>
                      <td className="text-muted">{spec.fileName ?? '—'}</td>
                      <td className="pe-0 text-end">
                        <button
                          className="btn btn-text-primary btn-sm"
                          onClick={() => setSelectedId(spec.id === selectedId ? null : spec.id)}
                        >
                          {spec.id === selectedId ? 'Gizle' : "Endpoint'ler"}
                        </button>
                        {canEdit && <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(spec)}>
                          Sil
                        </button>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>

      {selectedSpec && (
        <div className="card mt-6 border-0">
          <div className="card-body p-5">
            <h2 className="card-title mb-4 text-lg">{selectedSpec.title} — endpoint'ler</h2>
            <div className="overflow-x-auto">
              <table className="table whitespace-nowrap">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Method</th>
                    <th scope="col">Path</th>
                    <th scope="col">Açıklama</th>
                    <th scope="col">Tag</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {endpoints.map((endpoint) => (
                    <tr key={endpoint.id} className={endpoint.deprecated ? 'deprecated' : undefined}>
                      <td className="ps-0">
                        <span className={`badge w-16 justify-center font-mono ${methodBadgeClass(endpoint.httpMethod)}`}>
                          {endpoint.httpMethod}
                        </span>
                      </td>
                      <td>
                        <code>{endpoint.path}</code>
                        {endpoint.deprecated && <span className="badge badge-subtle-neutral ms-2">deprecated</span>}
                      </td>
                      <td className="whitespace-normal">
                        {endpoint.summary ?? <span className="text-muted">{endpoint.operationId ?? '—'}</span>}
                      </td>
                      <td className="text-muted">{endpoint.tag ?? '—'}</td>
                      <td className="pe-0 text-end">
                        {canEdit && <button className="btn btn-text-primary btn-sm" onClick={() => onTryEndpoint(endpoint)}>
                          Dene
                        </button>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}
    </>
  )
}
