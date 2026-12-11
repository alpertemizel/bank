// Backend'deki /api/projects/{projectId}/environments uç noktalarıyla konuşan fonksiyonlar.
// projects.ts ile aynı kalıp; tek fark her fonksiyonun projectId alması (iç içe kaynak).
import { request } from './client'

// Backend'deki EnvironmentResponse record'unun karşılığı.
export type Environment = {
  id: number
  projectId: number
  name: string
  baseUrl: string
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
