// Backend'deki /api/schedules (zamanlanmış çalıştırma) uç noktalarıyla konuşan fonksiyonlar.
import { request } from './client'
import type { EnvironmentChoice } from './environments'
import type { EnvironmentMap } from './scenarios'

export type ScheduleStatus = 'PASSED' | 'FAILED' | 'ERROR'

export type Schedule = {
  id: number
  name: string
  // Takım ya da senaryo: ikisinden yalnızca biri dolu, diğeri null.
  suiteId: number | null
  suiteName: string | null
  scenarioId: number | null
  scenarioName: string | null
  // Takımdaki her proje hangi ortamda çalışacak.
  environments: EnvironmentChoice[]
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
  // Tam olarak biri dolu olmalı (değilse backend 400 verir).
  suiteId: number | null
  scenarioId: number | null
  environments: EnvironmentMap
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

const BASE = '/api/schedules'

export function listSchedules(): Promise<Schedule[]> {
  return request<Schedule[]>(BASE)
}

export function createSchedule(body: ScheduleRequest): Promise<Schedule> {
  return request<Schedule>(BASE, { method: 'POST', body: JSON.stringify(body) })
}

export function updateSchedule(id: number, body: ScheduleRequest): Promise<Schedule> {
  return request<Schedule>(`${BASE}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteSchedule(id: number): Promise<void> {
  return request<void>(`${BASE}/${id}`, { method: 'DELETE' })
}

// Cron ifadesini kaydetmeden denetler ve sonraki çalışma zamanlarını döner. Geçersizse ApiError (400).
// signal: kullanıcı yazmaya devam edince eski isteği iptal edebilmek için (AbortController).
export function previewCron(cron: string, timeZone: string, signal?: AbortSignal): Promise<CronPreview> {
  const params = new URLSearchParams({ cron, timeZone })
  return request<CronPreview>(`/api/schedules/preview?${params}`, { signal })
}
