// Backend'deki /api/projects uç noktalarıyla konuşan fonksiyonlar.
// Ekranlar fetch detaylarını bilmez; sadece bu fonksiyonları çağırır.
// Backend'deki Controller → Service ayrımının frontend'deki karşılığı gibi düşünebilirsin.
import { request } from './client'

// type: TypeScript'te bir verinin "şeklini" tarif eder. Backend'deki ProjectResponse record'unun aynısı.
// Tarih alanları JSON'da metin (string) olarak gelir, ör. "2026-12-10T14:47:27Z".
export type Project = {
  id: number
  name: string
  description: string | null
  createdAt: string
  updatedAt: string
}

// Bir projenin kısa kimliği (id + ad). Senaryo ve takımlar hangi projelerin testlerini içerdiğini böyle söyler.
export type ProjectRef = {
  id: number
  name: string
}

// Backend'deki ProjectRequest record'unun karşılığı.
export type ProjectRequest = {
  name: string
  description?: string
}

export function listProjects(): Promise<Project[]> {
  return request<Project[]>('/api/projects')
}

export function getProject(id: number): Promise<Project> {
  return request<Project>(`/api/projects/${id}`)
}

export function createProject(body: ProjectRequest): Promise<Project> {
  return request<Project>('/api/projects', { method: 'POST', body: JSON.stringify(body) })
}

export function deleteProject(id: number): Promise<void> {
  return request<void>(`/api/projects/${id}`, { method: 'DELETE' })
}
