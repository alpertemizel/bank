// Backend'deki /api/projects/{projectId}/environments uç noktalarıyla konuşan fonksiyonlar.
// projects.ts ile aynı kalıp; tek fark her fonksiyonun projectId alması (iç içe kaynak).
import { request } from './client'

// Backend'deki EnvironmentResponse record'unun karşılığı.
export type Environment = {
  id: number
  projectId: number
  name: string
  baseUrl: string
  // Kimlik bilgisi yoksa null.
  credential: CredentialSummary | null
  createdAt: string
  updatedAt: string
}

// Backend'deki EnvironmentRequest record'unun karşılığı. Hem oluşturma hem güncellemede kullanılır.
export type EnvironmentRequest = {
  name: string
  baseUrl: string
}

// Ortak yol parçası: her fonksiyonda aynı adresi tekrar yazmamak için.
function basePath(projectId: number): string {
  return `/api/projects/${projectId}/environments`
}

export function listEnvironments(projectId: number): Promise<Environment[]> {
  return request<Environment[]>(basePath(projectId))
}

export function createEnvironment(projectId: number, body: EnvironmentRequest): Promise<Environment> {
  return request<Environment>(basePath(projectId), { method: 'POST', body: JSON.stringify(body) })
}

export function updateEnvironment(projectId: number, id: number, body: EnvironmentRequest): Promise<Environment> {
  return request<Environment>(`${basePath(projectId)}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteEnvironment(projectId: number, id: number): Promise<void> {
  return request<void>(`${basePath(projectId)}/${id}`, { method: 'DELETE' })
}

// --- Kimlik bilgisi: /api/projects/{projectId}/environments/{id}/credential ---

// TypeScript "union type": değer yalnızca bu üç metinden biri olabilir. Backend'deki AuthType enum'unun karşılığı.
export type AuthType = 'BEARER' | 'BASIC' | 'API_KEY'

// Backend'deki CredentialSummary. Sırrın kendisi yok; yalnızca maskeli hali ("****abcd").
export type CredentialSummary = {
  authType: AuthType
  username: string | null
  headerName: string | null
  maskedSecret: string
}

// Backend'deki CredentialRequest. secret boş bırakılırsa (ve tip aynıysa) kayıtlı sır korunur.
export type CredentialRequest = {
  authType: AuthType
  username?: string
  headerName?: string
  secret?: string
}

export function saveCredential(projectId: number, environmentId: number, body: CredentialRequest): Promise<Environment> {
  return request<Environment>(`${basePath(projectId)}/${environmentId}/credential`, {
    method: 'PUT',
    body: JSON.stringify(body),
  })
}

export function deleteCredential(projectId: number, environmentId: number): Promise<void> {
  return request<void>(`${basePath(projectId)}/${environmentId}/credential`, { method: 'DELETE' })
}
