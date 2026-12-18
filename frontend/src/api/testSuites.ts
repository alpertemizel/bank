// Backend'deki /api/test-suites uç noktalarıyla konuşan fonksiyonlar.
// Takımlar da senaryolar gibi projeye bağlı değil: farklı projelerin testleri bir takımda olabilir.
import { request } from './client'
import type { EnvironmentChoice } from './environments'
import type { ProjectRef } from './projects'
import type { RunStarted } from './runs'
import type { EnvironmentMap } from './scenarios'
import type { TestRunResponse } from './testCases'

// Takımdaki bir test. position 1'den başlar.
export type TestSuiteItem = {
  position: number
  testCaseId: number
  testCaseName: string
  method: string
  path: string
  projectId: number
  projectName: string
}

export type TestSuite = {
  id: number
  name: string
  description: string | null
  projects: ProjectRef[]
  testCases: TestSuiteItem[]
  // Varsayılan başlangıç değişkenleri; çalıştırırken/zamanlamada girilen değer bunların üzerine yazar.
  defaultVariables: Record<string, string>
  // Dışarıdan verilmesi gereken değişkenler: bir testte kullanılıp o testin kendisinin çekmedikleri.
  // Testler bağımsız olduğu için bir testin çektiği değer diğerine geçmez; o da burada listelenir.
  inputVariables: string[]
  createdAt: string
  updatedAt: string
}

// Kaydederken testleri yalnızca id olarak, çalışma sırasıyla gönderiyoruz. Bir test bir kez geçebilir.
export type TestSuiteRequest = {
  name: string
  description: string | null
  testCaseIds: number[]
  // Düz metin saklanır: adı token/şifre gibi olan değişken kabul edilmez.
  defaultVariables: Record<string, string>
}

// Senaryodan farklı olarak "atlandı" yok: bir testin kalması diğerlerini durdurmaz. Süre sınırı aşılırsa
// kalan testler çalışmaz: results takımdan kısa kalır, stopReason nedenini söyler.
export type SuiteRunResponse = {
  suiteId: number
  suiteName: string
  // Proje başına seçilen ortamlar. Eski kayıtlarda bunun yerine tek bir environmentName var.
  environments?: EnvironmentChoice[]
  environmentName?: string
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

const BASE = '/api/test-suites'

export function listTestSuites(): Promise<TestSuite[]> {
  return request<TestSuite[]>(BASE)
}

export function createTestSuite(body: TestSuiteRequest): Promise<TestSuite> {
  return request<TestSuite>(BASE, { method: 'POST', body: JSON.stringify(body) })
}

export function updateTestSuite(id: number, body: TestSuiteRequest): Promise<TestSuite> {
  return request<TestSuite>(`${BASE}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteTestSuite(id: number): Promise<void> {
  return request<void>(`${BASE}/${id}`, { method: 'DELETE' })
}

// Test setini arka planda başlatır (Faz 6a): beklemeden çalıştırma numarası döner. Sonuç waitForRun(runId) ile
// alınır; bu sırada ilerleme görünür ve "İptal" edilebilir.
export function startTestSuite(
  id: number,
  environments: EnvironmentMap,
  variables: Record<string, string>,
): Promise<RunStarted> {
  return request<RunStarted>(`${BASE}/${id}/run?async=true`, {
    method: 'POST',
    body: JSON.stringify({ environments, variables }),
  })
}
