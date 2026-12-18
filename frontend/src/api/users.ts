// Kullanıcı yönetimi (/api/users, yalnızca sistem yöneticisi), API üyeleri ve CI erişim anahtarları.
import type { ProjectRole } from './auth'
import { request } from './client'

export type User = {
  id: number
  username: string
  displayName: string
  admin: boolean
  enabled: boolean
  mustChangePassword: boolean
  createdAt: string
}

export function listUsers(): Promise<User[]> {
  return request<User[]>('/api/users')
}

export function createUser(body: { username: string; displayName: string; password: string; admin: boolean }): Promise<User> {
  return request<User>('/api/users', { method: 'POST', body: JSON.stringify(body) })
}

export function updateUser(id: number, body: { displayName: string; admin: boolean; enabled: boolean }): Promise<User> {
  return request<User>(`/api/users/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function resetPassword(id: number, password: string): Promise<User> {
  return request<User>(`/api/users/${id}/password`, { method: 'POST', body: JSON.stringify({ password }) })
}

// --- API üyeleri: /api/projects/{projectId}/members (o API'nin yöneticisi) ---

export type Member = {
  userId: number
  username: string
  displayName: string
  enabled: boolean
  role: ProjectRole
}

export function listMembers(projectId: number): Promise<Member[]> {
  return request<Member[]>(`/api/projects/${projectId}/members`)
}

// Üye yoksa ekler, varsa rolünü değiştirir.
export function saveMember(projectId: number, username: string, role: ProjectRole): Promise<Member> {
  return request<Member>(`/api/projects/${projectId}/members`, { method: 'PUT', body: JSON.stringify({ username, role }) })
}

export function removeMember(projectId: number, userId: number): Promise<void> {
  return request<void>(`/api/projects/${projectId}/members/${userId}`, { method: 'DELETE' })
}

// --- Kendi erişim anahtarları: /api/tokens ---

export type ApiToken = {
  id: number
  name: string
  // Anahtarın son 4 karakteri; hangisi olduğunu tanımak için.
  hint: string
  createdAt: string
  expiresAt: string
  lastUsedAt: string | null
  // Anahtarın kendisi: yalnızca oluşturma yanıtında dolu, bir daha gösterilemez.
  token: string | null
}

export function listTokens(): Promise<ApiToken[]> {
  return request<ApiToken[]>('/api/tokens')
}

export function createToken(name: string, days: number): Promise<ApiToken> {
  return request<ApiToken>('/api/tokens', { method: 'POST', body: JSON.stringify({ name, days }) })
}

export function deleteToken(id: number): Promise<void> {
  return request<void>(`/api/tokens/${id}`, { method: 'DELETE' })
}
