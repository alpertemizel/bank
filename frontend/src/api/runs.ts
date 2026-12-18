// Backend'deki /api/runs (çalıştırma geçmişi) uç noktalarıyla konuşan fonksiyonlar.
// Geçmiş tüm projeler için tek liste; projectId verilirse o projeye dokunan çalıştırmalar gelir.
import { request } from './client'
import type { ColumnType, DatasetRow } from './datasets'
import type { CredentialSummary, EnvironmentVariable } from './environments'
import type { Assignment, ScenarioRunResponse, StepPhase, StepType } from './scenarios'
import type { TestCase, TestRunResponse } from './testCases'
import type { SuiteRunResponse } from './testSuites'

export type RunKind = 'TEST' | 'SCENARIO' | 'SUITE'

// Çalıştırmayı kim başlattı: kullanıcı (MANUAL) ya da zamanlayıcı (SCHEDULE).
export type RunTrigger = 'MANUAL' | 'SCHEDULE'

// Listedeki bir satır. environmentId, ortam sonradan silindiyse ya da çalıştırma birden çok projeye
// dokunduysa null olur; ortam(lar)ın adı yine environmentName'de ("Auth: DEV, PayHub: TEST").
export type RunSummary = {
  id: number
  // Çalıştırmanın dokunduğu projeler.
  projectIds: number[]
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

export function listRuns(projectId: number | null, page: number, kind: RunKind | null): Promise<RunPage> {
  // URLSearchParams: ?page=0&kind=SUITE gibi sorgu metnini doğru kodlayarak (ör. boşluk → %20) üretir.
  const params = new URLSearchParams({ page: String(page) })
  if (projectId !== null) params.set('projectId', String(projectId))
  if (kind !== null) params.set('kind', kind)
  return request<RunPage>(`/api/runs?${params}`)
}

export async function getRun(id: number): Promise<RunDetail> {
  const raw = await request<{ summary: RunSummary; result: unknown }>(`/api/runs/${id}`)
  // "as RunDetail": result'ın kind'a uyduğunu derleyici bilemez; backend bunu garanti ediyor.
  return { kind: raw.summary.kind, summary: raw.summary, result: raw.result } as RunDetail
}

// --- Anlık görüntü (Faz 5a): çalıştırmada kullanılan tanımların değişmez kopyası ---

// Senaryo adımının kopyadaki hali (backend'deki ScenarioStep). Testin yalnızca id'si var; tam hali testCases'te.
export type SnapshotStep = {
  testCaseId: number | null
  stepKey: string
  type: StepType
  phase: StepPhase
  name: string | null
  condition: string | null
  delayMs: number | null
  assignments: Assignment[] | null
  untilCondition: string | null
  pollIntervalMs: number | null
  pollTimeoutMs: number | null
}

export type ScenarioDefinition = {
  id: number
  name: string
  description: string | null
  updatedAt: string
  datasetId: number | null
  defaultVariables: Record<string, string>
  steps: SnapshotStep[]
}

export type SuiteDefinition = {
  id: number
  name: string
  description: string | null
  updatedAt: string
  defaultVariables: Record<string, string>
  // Testler, çalışma sırasıyla.
  testCaseIds: number[]
}

// Seçilen ortamın o anki hali. Sırların değeri yok: kimlik bilgisi maskeli özet, gizli değişkenin değeri null.
// variables: yalnızca çalıştırmanın kullandığı ({{env.x}} / {{secret.x}}) değişkenler.
export type EnvironmentSnapshot = {
  projectId: number
  projectName: string
  environmentId: number
  name: string
  baseUrl: string
  credential: CredentialSummary | null
  variables: EnvironmentVariable[]
}

export type DatasetSnapshot = {
  id: number
  name: string
  columns: string[]
  columnTypes: Record<string, ColumnType>
  rows: DatasetRow[]
}

// Backend'deki RunSnapshot. JSON'da haritaların anahtarı metindir: testCases["12"], environments["3"].
export type RunSnapshot = {
  formatVersion: number
  // Senaryoda ScenarioDefinition, test setinde SuiteDefinition, tek testte null. Hangisi olduğu çalıştırmanın
  // türünden (RunKind) bilinir.
  definition: ScenarioDefinition | SuiteDefinition | null
  testCases: Record<string, TestCase>
  dataset: DatasetSnapshot | null
  environments: Record<string, EnvironmentSnapshot>
  // Başlangıç değişkenleri; adı şifre/token gibi olanların değeri "****".
  variables: Record<string, string>
}

export type RunSnapshotResponse = {
  runId: number
  // Aynı testin/senaryonun/test setinin bir önceki (kopyası olan) çalıştırması; yoksa null.
  previousRunId: number | null
  previousStartedAt: string | null
  // Kopyalar saklanmaya başlamadan önceki çalıştırmalarda null.
  snapshot: RunSnapshot | null
}

export function getRunSnapshot(id: number): Promise<RunSnapshotResponse> {
  return request<RunSnapshotResponse>(`/api/runs/${id}/snapshot`)
}
