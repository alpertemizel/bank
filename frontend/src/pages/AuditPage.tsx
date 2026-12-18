import { RefreshCw } from 'lucide-react'
import { useEffect, useState } from 'react'
import { listAuditEvents, type AuditAction, type AuditPage as AuditPageData, type AuditTargetType } from '../api/audit'
import { errorMessage } from '../api/client'
import { listProjects, type Project } from '../api/projects'
import { useSession } from '../session/useSession'

// Record<A, B>: "A'nın her değeri için bir B". Backend'e yeni bir işlem türü eklenip burası unutulursa
// TypeScript derleme hatası verir (npm run build), etiketsiz kalan tür olmaz.
const actionLabels: Record<AuditAction, string> = {
  CREATE: 'Oluşturdu',
  UPDATE: 'Güncelledi',
  DELETE: 'Sildi',
  IMPORT: 'İçe aktardı',
  CREDENTIAL_SET: 'Kimlik bilgisi kaydetti',
  CREDENTIAL_DELETE: 'Kimlik bilgisi sildi',
  RUN: 'Çalıştırdı',
  SEND: 'İstek gönderdi',
  PURGE: 'Eski kayıtları sildi',
  CANCEL: 'İptal etti',
  LOGIN: 'Giriş yaptı',
  LOGIN_FAILED: 'Hatalı giriş',
  PASSWORD_CHANGE: 'Şifre değiştirdi',
}

// Renk, işlemin "ağırlığını" gösterir: silme kırmızı, sırla ilgili işlemler sarı, çalıştırma mavi.
const actionBadges: Record<AuditAction, string> = {
  CREATE: 'badge-subtle-success',
  UPDATE: 'badge-subtle-neutral',
  DELETE: 'badge-subtle-danger',
  IMPORT: 'badge-subtle-success',
  CREDENTIAL_SET: 'badge-subtle-warning',
  CREDENTIAL_DELETE: 'badge-subtle-warning',
  RUN: 'badge-subtle-info',
  SEND: 'badge-subtle-info',
  PURGE: 'badge-subtle-danger',
  CANCEL: 'badge-subtle-warning',
  LOGIN: 'badge-subtle-neutral',
  LOGIN_FAILED: 'badge-subtle-danger',
  PASSWORD_CHANGE: 'badge-subtle-warning',
}

const targetLabels: Record<AuditTargetType, string> = {
  PROJECT: 'API',
  ENVIRONMENT: 'Ortam',
  API_SPEC: 'API tanımı',
  TEST_CASE: 'Test',
  SCENARIO: 'Senaryo',
  TEST_SUITE: 'Test seti',
  EXPLORER_REQUEST: 'Explorer isteği',
  RUN_HISTORY: 'Çalıştırma geçmişi',
  REGRESSION_BASELINE: 'Regresyon referansı',
  SCHEDULE: 'Zamanlama',
  DATASET: 'Veri seti',
  USER: 'Kullanıcı',
  MEMBER: 'Üye',
  API_TOKEN: 'Erişim anahtarı',
}

// Denetim kaydı ("/audit"): kim, ne zaman, hangi projede neyi değiştirdi ya da çalıştırdı.
// Kayıtlar yalnızca okunur; ekrandan silinemez/değiştirilemez (veritabanı da izin vermez).
// Silinmiş projelerin kayıtları da burada görünür; bu yüzden ekran proje sayfasının içinde değil, ayrı.
export default function AuditPage() {
  // Sistem yöneticisi hepsini görür; API yöneticisi yalnızca yöneticisi olduğu API'leri, birini seçerek.
  const { user, can } = useSession()
  const managedIds = Object.keys(user.roles).map(Number).filter((id) => can('MANAGE', id))
  const [projects, setProjects] = useState<Project[]>([])
  const [projectId, setProjectId] = useState<number | null>(user.admin ? null : managedIds[0] ?? null)
  const [page, setPage] = useState(0)
  const [data, setData] = useState<AuditPageData | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)
  const [reloadCount, setReloadCount] = useState(0)

  useEffect(() => {
    listProjects().then(setProjects).catch((e) => setError(errorMessage(e)))
  }, [])

  useEffect(() => {
    // ignore: bkz. RunHistorySection; filtre değişirse geç gelen eski yanıt yenisini ezmesin.
    let ignore = false
    setLoading(true)
    listAuditEvents(projectId, page)
      .then((loaded) => {
        if (!ignore) {
          setData(loaded)
          setError(null)
        }
      })
      .catch((e) => {
        if (!ignore) setError(errorMessage(e))
      })
      .finally(() => {
        if (!ignore) setLoading(false)
      })
    return () => {
      ignore = true
    }
  }, [projectId, page, reloadCount])

  // Map: id → proje adı. Listede her satır için projects.find(...) yapmaktan hızlı ve okunaklı.
  const projectNames = new Map(projects.map((p) => [p.id, p.name]))

  function projectLabel(id: number | null) {
    if (id === null) return <span className="text-muted">—</span>
    const name = projectNames.get(id)
    return name ?? <span className="text-muted">#{id} (silinmiş)</span>
  }

  return (
    <>
      <h1 className="mb-2 text-2xl font-bold">Denetim kaydı</h1>
      <p className="mb-6 text-muted">
        Yapılandırma değişiklikleri, çalıştırmalar ve API Explorer istekleri. Kayıtlar değiştirilemez ve silinemez;
        token, şifre gibi sırlar kayda hiç yazılmaz.
      </p>

      <div className="card border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <select
              aria-label="API"
              className="form-select form-select-sm w-auto"
              value={projectId ?? ''}
              onChange={(e) => {
                setProjectId(e.target.value === '' ? null : Number(e.target.value))
                setPage(0)
              }}
            >
              {user.admin && <option value="">Tüm API'ler</option>}
              {projects.filter((p) => can('MANAGE', p.id)).map((p) => (
                <option key={p.id} value={p.id}>{p.name}</option>
              ))}
            </select>
            <button
              type="button"
              className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1"
              onClick={() => setReloadCount((c) => c + 1)}
              disabled={loading}
            >
              <RefreshCw size={14} /> Yenile
            </button>
          </div>

          {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

          {data === null ? (
            !error && <p className="mb-0 text-muted">Yükleniyor…</p>
          ) : data.items.length === 0 ? (
            <p className="mb-0 text-muted">Kayıt yok.</p>
          ) : (
            <>
              <div className="overflow-x-auto">
                <table className="table">
                  <thead>
                    <tr>
                      <th scope="col" className="ps-0">Zaman</th>
                      <th scope="col">Kullanıcı</th>
                      <th scope="col">API</th>
                      <th scope="col">İşlem</th>
                      <th scope="col">Hedef</th>
                      <th scope="col" className="pe-0">Ayrıntı</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.items.map((event) => (
                      <tr key={event.id}>
                        <td className="ps-0 whitespace-nowrap text-muted">
                          {new Date(event.occurredAt).toLocaleString('tr-TR')}
                        </td>
                        <td className="whitespace-nowrap">{event.actor}</td>
                        <td className="whitespace-nowrap">{projectLabel(event.projectId)}</td>
                        <td className="whitespace-nowrap">
                          <span className={`badge ${actionBadges[event.action]}`}>{actionLabels[event.action]}</span>
                        </td>
                        <td className="min-w-48">
                          <span className="text-muted">{targetLabels[event.targetType]}</span>{' '}
                          <span className="font-semibold">{event.targetName}</span>
                        </td>
                        {/* wrap-anywhere: uzun URL'ler satır içinde kırılsın. min-w-72: sütun dar ekranda bile okunur kalsın;
                            sığmazsa tablo (sayfa değil) yana kayar. */}
                        <td className="min-w-72 pe-0 text-sm wrap-anywhere">{event.details ?? <span className="text-muted">—</span>}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              {data.totalPages > 1 && (
                <div className="mt-3 flex items-center justify-end gap-3 text-sm">
                  <span className="text-muted">
                    Sayfa {data.page + 1}/{data.totalPages} · {data.totalElements} kayıt
                  </span>
                  <button className="btn btn-outline-neutral btn-sm" disabled={page === 0 || loading}
                          onClick={() => setPage(page - 1)}>
                    Daha yeni
                  </button>
                  <button className="btn btn-outline-neutral btn-sm" disabled={page + 1 >= data.totalPages || loading}
                          onClick={() => setPage(page + 1)}>
                    Daha eski
                  </button>
                </div>
              )}
            </>
          )}
        </div>
      </div>
    </>
  )
}
