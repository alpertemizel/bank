// Giriş, çıkış ve oturum bilgisi: backend'deki /api/auth uç noktaları.
import { request } from './client'

// Kullanıcının bir API'deki rolü. Sistem yöneticisinin rolü yoktur; her şeye yetkilidir (admin: true).
export type ProjectRole = 'VIEWER' | 'EDITOR' | 'ADMIN'

export const roleLabels: Record<ProjectRole, string> = {
  VIEWER: 'İzleyici',
  EDITOR: 'Editör',
  ADMIN: 'Yönetici',
}

export type SessionUser = {
  id: number
  username: string
  displayName: string
  admin: boolean
  // Şifreyi başkası belirledi: kullanıcı kendi şifresini seçmeden başka hiçbir şey yapamaz.
  mustChangePassword: boolean
  // API id'si → rol.
  roles: Record<number, ProjectRole>
}

// setupRequired: henüz hiç kullanıcı yok; ekran "ilk yöneticiyi oluştur" formunu gösterir.
export type Session = {
  setupRequired: boolean
  user: SessionUser | null
}

function post<T>(path: string, body?: unknown): Promise<T> {
  return request<T>(`/api/auth/${path}`, { method: 'POST', body: body === undefined ? undefined : JSON.stringify(body) })
}

export function getSession(): Promise<Session> {
  return request<Session>('/api/auth/session')
}

export function login(username: string, password: string): Promise<Session> {
  return post<Session>('login', { username, password })
}

export function setupFirstAdmin(username: string, displayName: string, password: string): Promise<Session> {
  return post<Session>('setup', { username, displayName, password })
}

export function changePassword(currentPassword: string, newPassword: string): Promise<Session> {
  return post<Session>('password', { currentPassword, newPassword })
}

export function logout(): Promise<void> {
  return post<void>('logout')
}
