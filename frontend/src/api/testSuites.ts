// Backend'deki /api/projects/{projectId}/test-suites uç noktalarıyla konuşan fonksiyonlar.
import { request } from './client'
import type { TestRunResponse } from './testCases'

// Takımdaki bir test. position 1'den başlar.
export type TestSuiteItem = {
  position: number
  testCaseId: number
  testCaseName: string
  method: string
  path: string
}

export type TestSuite = {
  id: number
  projectId: number
  name: string
  description: string | null
  testCases: TestSuiteItem[]
  createdAt: string
  updatedAt: string
}

// Kaydederken testleri yalnızca id olarak, çalışma sırasıyla gönderiyoruz. Bir test bir kez geçebilir.
export type TestSuiteRequest = {
  name: string
  description: string | null
  testCaseIds: number[]
}

// Senaryodan farklı olarak "atlandı" yok: bir testin kalması diğerlerini durdurmaz. Süre sınırı aşılırsa
// kalan testler çalışmaz: results takımdan kısa kalır, stopReason nedenini söyler.
export type SuiteRunResponse = {
  suiteId: number
  suiteName: string
  environmentId: number
  environmentName: string
  startedAt: string
  durationMs: number
  passed: boolean
  passedTests: number
  totalTests: number
  // Sınır yüzünden erken durduysa nedeni. Eski geçmiş kayıtlarında alan hiç yok, bu yüzden "?" (isteğe bağlı).
  stopReason?: string | null
  results: TestRunResponse[]
  // Geçmişteki kaydın numarası. Yalnızca çalıştırma yanıtında dolu; geçmişten okunan sonuçta null/yok.
  runId?: number | null
}

function basePath(projectId: number): string {
  return `/api/projects/${projectId}/test-suites`
}

export function listTestSuites(projectId: number): Promise<TestSuite[]> {
  return request<TestSuite[]>(basePath(projectId))
}

export function createTestSuite(projectId: number, body: TestSuiteRequest): Promise<TestSuite> {
  return request<TestSuite>(basePath(projectId), { method: 'POST', body: JSON.stringify(body) })
}

export function updateTestSuite(projectId: number, id: number, body: TestSuiteRequest): Promise<TestSuite> {
  return request<TestSuite>(`${basePath(projectId)}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteTestSuite(projectId: number, id: number): Promise<void> {
  return request<void>(`${basePath(projectId)}/${id}`, { method: 'DELETE' })
}

export function runTestSuite(
  projectId: number,
  id: number,
  environmentId: number,
  variables: Record<string, string>,
): Promise<SuiteRunResponse> {
  return request<SuiteRunResponse>(`${basePath(projectId)}/${id}/run`, {
    method: 'POST',
    body: JSON.stringify({ environmentId, variables }),
  })
}
