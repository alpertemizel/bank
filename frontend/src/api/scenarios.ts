// Backend'deki /api/projects/{projectId}/scenarios uç noktalarıyla konuşan fonksiyonlar.
import { request } from './client'
import type { TestRunResponse } from './testCases'

// Senaryonun bir adımı: hangi test, kaçıncı sırada. position 1'den başlar.
export type ScenarioStep = {
  position: number
  testCaseId: number
  testCaseName: string
  method: string
  path: string
}

export type Scenario = {
  id: number
  projectId: number
  name: string
  description: string | null
  steps: ScenarioStep[]
  createdAt: string
  updatedAt: string
}

// Kaydederken adımları yalnızca test id'leri olarak, çalışma sırasıyla gönderiyoruz.
export type ScenarioRequest = {
  name: string
  description: string | null
  testCaseIds: number[]
}

// SKIPPED: önceki bir adım kaldığı için bu adım hiç çalıştırılmadı (result null).
export type StepStatus = 'PASSED' | 'FAILED' | 'SKIPPED'

export type ScenarioStepResult = {
  position: number
  testCaseId: number
  testCaseName: string
  status: StepStatus
  result: TestRunResponse | null
}

export type ScenarioRunResponse = {
  scenarioId: number
  scenarioName: string
  environmentId: number
  environmentName: string
  startedAt: string
  durationMs: number
  passed: boolean
  passedSteps: number
  totalSteps: number
  // Süre sınırı gibi bir sınır yüzünden erken durduysa nedeni; eski geçmiş kayıtlarında yok.
  stopReason?: string | null
  steps: ScenarioStepResult[]
}

function basePath(projectId: number): string {
  return `/api/projects/${projectId}/scenarios`
}

export function listScenarios(projectId: number): Promise<Scenario[]> {
  return request<Scenario[]>(basePath(projectId))
}

export function createScenario(projectId: number, body: ScenarioRequest): Promise<Scenario> {
  return request<Scenario>(basePath(projectId), { method: 'POST', body: JSON.stringify(body) })
}

export function updateScenario(projectId: number, id: number, body: ScenarioRequest): Promise<Scenario> {
  return request<Scenario>(`${basePath(projectId)}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteScenario(projectId: number, id: number): Promise<void> {
  return request<void>(`${basePath(projectId)}/${id}`, { method: 'DELETE' })
}

export function runScenario(
  projectId: number,
  id: number,
  environmentId: number,
  variables: Record<string, string>,
): Promise<ScenarioRunResponse> {
  return request<ScenarioRunResponse>(`${basePath(projectId)}/${id}/run`, {
    method: 'POST',
    body: JSON.stringify({ environmentId, variables }),
  })
}
