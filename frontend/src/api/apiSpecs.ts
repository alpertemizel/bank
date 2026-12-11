// Backend'deki /api/projects/{projectId}/api-specs uç noktalarıyla konuşan fonksiyonlar.
import { request } from './client'

// Backend'deki ApiSpecResponse record'unun karşılığı.
export type ApiSpec = {
  id: number
  projectId: number
  title: string
  version: string | null
  fileName: string | null
  endpointCount: number
  createdAt: string
}

// Backend'deki ApiEndpointResponse record'unun karşılığı.
export type ApiEndpoint = {
  id: number
  apiSpecId: number
  httpMethod: string
  path: string
  operationId: string | null
  summary: string | null
  tag: string | null
  deprecated: boolean
}

function basePath(projectId: number): string {
  return `/api/projects/${projectId}/api-specs`
}

export function listApiSpecs(projectId: number): Promise<ApiSpec[]> {
  return request<ApiSpec[]>(basePath(projectId))
}

export function listApiEndpoints(projectId: number, specId: number): Promise<ApiEndpoint[]> {
  return request<ApiEndpoint[]>(`${basePath(projectId)}/${specId}/endpoints`)
}

// FormData: tarayıcının "dosya yükleme formu" gövdesi. Backend'deki @RequestParam("file") bu
// "file" alanını okur.
export function importApiSpec(projectId: number, file: File): Promise<ApiSpec> {
  const body = new FormData()
  body.append('file', file)
  return request<ApiSpec>(basePath(projectId), { method: 'POST', body })
}

export function deleteApiSpec(projectId: number, id: number): Promise<void> {
  return request<void>(`${basePath(projectId)}/${id}`, { method: 'DELETE' })
}
