// Backend'deki /api/projects uç noktalarıyla konuşan fonksiyonlar.
// Ekran (App.tsx) fetch detaylarını bilmez; sadece bu fonksiyonları çağırır.
// Backend'deki Controller → Service ayrımının frontend'deki karşılığı gibi düşünebilirsin.

// type: TypeScript'te bir verinin "şeklini" tarif eder. Backend'deki ProjectResponse record'unun aynısı.
// Tarih alanları JSON'da metin (string) olarak gelir, ör. "2026-12-10T14:47:27Z".
export type Project = {
  id: number
  name: string
  description: string | null
  createdAt: string
  updatedAt: string
}

// Backend'deki ProjectRequest record'unun karşılığı.
export type ProjectRequest = {
  name: string
  description?: string
}

// Backend hata durumunda ProblemDetail döner: {"status":409,"detail":"Bu isimde bir proje zaten var: ..."}.
// Bu sınıf o "detail" mesajını taşır; ekran doğrudan kullanıcıya gösterebilir.
export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

// async/await: fetch sonucu hemen gelmez (ağ isteği). "await", sonuç gelene kadar bekler;
// "async" fonksiyon da sonucu bir Promise (ileride gelecek değer) olarak döner.
async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init?.headers },
  })

  if (!response.ok) {
    // Hata gövdesi her zaman JSON olmayabilir (ör. backend kapalıysa proxy 502 döner).
    const problem = await response.json().catch(() => null)
    throw new ApiError(response.status, problem?.detail ?? `İstek başarısız oldu (HTTP ${response.status})`)
  }

  // 204 No Content (silme) yanıtında gövde yoktur.
  if (response.status === 204) {
    return undefined as T
  }
  return response.json() as Promise<T>
}

export function listProjects(): Promise<Project[]> {
  return request<Project[]>('/api/projects')
}

export function createProject(body: ProjectRequest): Promise<Project> {
  return request<Project>('/api/projects', { method: 'POST', body: JSON.stringify(body) })
}

export function deleteProject(id: number): Promise<void> {
  return request<void>(`/api/projects/${id}`, { method: 'DELETE' })
}
