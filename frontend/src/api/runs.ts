// Backend'deki /api/projects/{projectId}/runs (çalıştırma geçmişi) uç noktalarıyla konuşan fonksiyonlar.
import { request } from './client'
import type { ScenarioRunResponse } from './scenarios'
import type { TestRunResponse } from './testCases'
import type { SuiteRunResponse } from './testSuites'

export type RunKind = 'TEST' | 'SCENARIO' | 'SUITE'

// Çalıştırmayı kim başlattı: kullanıcı (MANUAL) ya da zamanlayıcı (SCHEDULE).
export type RunTrigger = 'MANUAL' | 'SCHEDULE'

// Listedeki bir satır. environmentId, ortam sonradan silindiyse null olur; adı yine environmentName'de.
export type RunSummary = {
  id: number
  kind: RunKind
  targetId: number
  targetName: string
  environmentId: number | null
  environmentName: string
  startedAt: string
  durationMs: number
  passed: boolean
  passedCount: number
  totalCount: number
  trigger: RunTrigger
}

export type RunPage = {
  items: RunSummary[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

// "Ayrılmış birleşim" (discriminated union): kind alanına bakınca result'ın tipi de belli olur.
// if (run.kind === 'SUITE') dedikten sonra TypeScript run.result'ı SuiteRunResponse olarak tanır.
// TypeScript bunu yalnızca en üst seviyedeki alanla yapabiliyor (summary.kind ile değil); bu yüzden
// backend'in {summary, result} yanıtına getRun içinde üstte bir kind ekliyoruz.
export type RunDetail = { summary: RunSummary } & (
  | { kind: 'TEST'; result: TestRunResponse }
  | { kind: 'SCENARIO'; result: ScenarioRunResponse }
  | { kind: 'SUITE'; result: SuiteRunResponse }
)

export function listRuns(projectId: number, page: number, kind: RunKind | null): Promise<RunPage> {
  // URLSearchParams: ?page=0&kind=SUITE gibi sorgu metnini doğru kodlayarak (ör. boşluk → %20) üretir.
  const params = new URLSearchParams({ page: String(page) })
  if (kind !== null) params.set('kind', kind)
  return request<RunPage>(`/api/projects/${projectId}/runs?${params}`)
}

export async function getRun(projectId: number, id: number): Promise<RunDetail> {
  const raw = await request<{ summary: RunSummary; result: unknown }>(`/api/projects/${projectId}/runs/${id}`)
  // "as RunDetail": result'ın kind'a uyduğunu derleyici bilemez; backend bunu garanti ediyor.
  return { kind: raw.summary.kind, summary: raw.summary, result: raw.result } as RunDetail
}
