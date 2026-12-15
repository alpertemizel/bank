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

export type ProjectHealth = {
  projectId: number
  name: string
  runs: number
  passed: number
  failed: number
}

export type FailingTest = {
  projectId: number
  projectName: string
  testCaseId: number
  name: string
  environmentName: string
  lastRunAt: string
  runId: number
}

export type RecentRun = {
  id: number
  // Yalnızca tek projeli çalıştırmada dolu. Çok projeli senaryo/takımda null; projectName "Auth, PayHub" gibi.
  projectId: number | null
  projectName: string | null
  kind: RunKind
  targetName: string
  environmentName: string
  startedAt: string
  durationMs: number
  passed: boolean
  passedCount: number
  totalCount: number
}

export type Dashboard = {
  projectId: number | null
  days: number
  from: string
  timeZone: string
  summary: DashboardSummary
  tests: TestStatus
  daily: DayPoint[]
  projects: ProjectHealth[]
  failingTests: FailingTest[]
  recentRuns: RecentRun[]
}

export function getDashboard(projectId: number | null, days: number): Promise<Dashboard> {
  // Tarayıcının saat dilimi (ör. "Europe/Istanbul"): günlük grafik kullanıcının gününe göre bölünsün.
  const tz = Intl.DateTimeFormat().resolvedOptions().timeZone
  // URLSearchParams: adres parametrelerini doğru biçimde (özel karakterleri kodlayarak) yazar.
  const params = new URLSearchParams({ days: String(days), tz })
  if (projectId !== null) params.set('projectId', String(projectId))
  return request<Dashboard>(`/api/dashboard?${params}`)
}
