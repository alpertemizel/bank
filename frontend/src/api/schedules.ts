// Backend'deki /api/projects/{projectId}/schedules (zamanlanmış çalıştırma) uç noktalarıyla konuşan fonksiyonlar.
import { request } from './client'

export type ScheduleStatus = 'PASSED' | 'FAILED' | 'ERROR'

export type Schedule = {
  id: number
  projectId: number
  name: string
  suiteId: number
  suiteName: string
  environmentId: number
  environmentName: string
  // Spring cron biçimi, 6 alan: saniye dakika saat gün ay haftanın-günü
  cron: string
  timeZone: string
  variables: Record<string, string>
  enabled: boolean
  // Tarihler UTC (ISO-8601) gelir; ekranda new Date(...) ile tarayıcının saatine çevrilir.
  nextRunAt: string | null
  lastRunAt: string | null
  // Son çalışmanın geçmiş kaydı. Takım hiç çalışamadıysa (ERROR) null.
  lastRunId: number | null
  lastStatus: ScheduleStatus | null
  lastMessage: string | null
  createdAt: string
  updatedAt: string
}

export type ScheduleRequest = {
  name: string
  suiteId: number
  environmentId: number
  cron: string
  timeZone: string
  variables: Record<string, string>
  enabled: boolean
}

export type CronPreview = {
  cron: string
  timeZone: string
  nextRuns: string[]
}

function basePath(projectId: number): string {
  return `/api/projects/${projectId}/schedules`
}

export function listSchedules(projectId: number): Promise<Schedule[]> {
  return request<Schedule[]>(basePath(projectId))
}

export function createSchedule(projectId: number, body: ScheduleRequest): Promise<Schedule> {
  return request<Schedule>(basePath(projectId), { method: 'POST', body: JSON.stringify(body) })
}

export function updateSchedule(projectId: number, id: number, body: ScheduleRequest): Promise<Schedule> {
  return request<Schedule>(`${basePath(projectId)}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteSchedule(projectId: number, id: number): Promise<void> {
  return request<void>(`${basePath(projectId)}/${id}`, { method: 'DELETE' })
}

// Cron ifadesini kaydetmeden denetler ve sonraki çalışma zamanlarını döner. Geçersizse ApiError (400).
// signal: kullanıcı yazmaya devam edince eski isteği iptal edebilmek için (AbortController).
export function previewCron(cron: string, timeZone: string, signal?: AbortSignal): Promise<CronPreview> {
  const params = new URLSearchParams({ cron, timeZone })
  return request<CronPreview>(`/api/schedules/preview?${params}`, { signal })
}
