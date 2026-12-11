// Backend'deki /api/projects/{projectId}/explorer uç noktasıyla konuşan fonksiyon.
import { request } from './client'

// Ad-değer çifti: hem başlıklar hem query parametreleri için. Backend'deki HttpHeader / QueryParam.
export type NameValue = {
  name: string
  value: string
}

// Backend'deki ExplorerRequest record'unun karşılığı.
export type ExplorerRequest = {
  environmentId: number
  method: string
  // Şablon olabilir: "/payments/{paymentId}". Süslü parantezli parçalar pathParams'tan doldurulur.
  path: string
  // Record<string, string>: anahtarı ve değeri metin olan nesne, ör. { paymentId: "PAY-001" }.
  pathParams: Record<string, string>
  queryParams: NameValue[]
  headers: NameValue[]
  body: string | null
}

// Backend'deki ExplorerResponse. Hassas başlıklar ve ortamın sırrı backend'de maskelenmiş gelir.
export type ExplorerResponse = {
  // Hedef API'nin durum kodu (404, 500 de olabilir; bu bir hata değil, sonuçtur).
  status: number
  reason: string | null
  durationMs: number
  method: string
  url: string
  requestHeaders: NameValue[]
  headers: NameValue[]
  contentType: string | null
  // İkili (resim, PDF...) yanıtta null.
  body: string | null
  bodySize: number
  bodyTruncated: boolean
  binaryBody: boolean
}

export function sendExplorerRequest(projectId: number, body: ExplorerRequest): Promise<ExplorerResponse> {
  return request<ExplorerResponse>(`/api/projects/${projectId}/explorer/send`, {
    method: 'POST',
    body: JSON.stringify(body),
  })
}
