// Backend'deki GET /api/dashboard uç noktası ve DashboardResponse tipleri.
import { request } from './client'
import type { RunKind } from './runs'

export type DashboardSummary = {
  totalRuns: number
  passedRuns: number
  failedRuns: number
  // 0–1 arası; hiç çalıştırma yoksa null
  successRate: number | null
  avgResponseMs: number | null
  p95ResponseMs: number | null
}

export type TestStatus = {
  total: number
  passing: number
  failing: number
  notRun: number
}

export type DayPoint = {
  date: string // "2026-12-14"
  passed: number
  failed: number
  avgResponseMs: number | null
  p95ResponseMs: number | null
}

// Bir önceki, aynı uzunluktaki dönem: kutucuklardaki "▲3" gibi değişimi hesaplamak için.
export type Previous = {
  totalRuns: number
  successRate: number | null
  p95ResponseMs: number | null
  failingTests: number
}

// Dashboard tablosunun bir satırı: bir senaryo ya da test seti.
export type TargetStatus = {
  kind: Extract<RunKind, 'SCENARIO' | 'SUITE'>
  id: number
  name: string
  // last* alanları: son çalıştırma. Hiç çalışmadıysa hepsi null.
  lastRunId: number | null
  lastRunAt: string | null
  lastPassed: boolean | null
  lastPassedCount: number | null
  lastTotalCount: number | null
  lastScheduled: boolean
  // Seçili dönemdeki çalıştırma sayısı ve bunların kaçının geçtiği.
  runs: number
  passedRuns: number
  // Son 10 çalıştırmanın sonucu, eskiden yeniye (dönemden bağımsız).
  recent: boolean[]
}

export type Dashboard = {
  projectId: number | null
  days: number
  from: string
  timeZone: string
  summary: DashboardSummary
  tests: TestStatus
  previous: Previous
  daily: DayPoint[]
  // Önce kalanlar, sonra geçenler, en sonda hiç çalışmamışlar.
  targets: TargetStatus[]
}

export function getDashboard(projectId: number | null, days: number): Promise<Dashboard> {
  // Tarayıcının saat dilimi (ör. "Europe/Istanbul"): günlük grafik kullanıcının gününe göre bölünsün.
  const tz = Intl.DateTimeFormat().resolvedOptions().timeZone
  // URLSearchParams: adres parametrelerini doğru biçimde (özel karakterleri kodlayarak) yazar.
  const params = new URLSearchParams({ days: String(days), tz })
  if (projectId !== null) params.set('projectId', String(projectId))
  return request<Dashboard>(`/api/dashboard?${params}`)
}
