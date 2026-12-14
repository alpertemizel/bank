// Regresyon: test sonucundaki karşılaştırma ve /api/projects/{p}/test-cases/{id}/baselines uç noktaları.
import { request } from './client'

export type RegressionStatus = 'BASELINE_CREATED' | 'PASSED' | 'FAILED' | 'NOT_COMPARED'

// ADDED dışındakiler "kırıcı" fark: testi düşürür. ADDED (yeni alan) yalnızca bilgi.
export type DifferenceType = 'STATUS_CHANGED' | 'MISSING' | 'ADDED' | 'CHANGED' | 'TYPE_CHANGED' | 'BODY_CHANGED'

export type Difference = {
  type: DifferenceType
  path: string
  // JSON yazımıyla değerler: metinler tırnaklı ("ACTIVE"), sayılar tırnaksız.
  expected: string | null
  actual: string | null
}

// Backend'deki RegressionResult. Test case'te regresyon kontrolü kapalıysa test sonucunda null gelir.
export type RegressionResult = {
  status: RegressionStatus
  message: string
  baselineCapturedAt: string | null
  baselineSourceRunId: number | null
  differences: Difference[]
  truncated: boolean
}

// Bir testin bir ortamdaki referans yanıtı.
export type Baseline = {
  environmentId: number
  environmentName: string
  status: number
  contentType: string | null
  body: string | null
  sourceRunId: number | null
  capturedAt: string
}

function basePath(projectId: number, testCaseId: number): string {
  return `/api/projects/${projectId}/test-cases/${testCaseId}/baselines`
}

export function listBaselines(projectId: number, testCaseId: number): Promise<Baseline[]> {
  return request<Baseline[]>(basePath(projectId, testCaseId))
}

// Geçmişteki bir çalıştırmanın yanıtını (o çalıştırmanın ortamı için) yeni referans yapar.
export function acceptRunAsBaseline(projectId: number, testCaseId: number, runId: number): Promise<Baseline> {
  return request<Baseline>(basePath(projectId, testCaseId), { method: 'POST', body: JSON.stringify({ runId }) })
}

// Referansı siler; testin o ortamdaki bir sonraki başarılı çalıştırması yeni referans olur.
export function deleteBaseline(projectId: number, testCaseId: number, environmentId: number): Promise<void> {
  return request<void>(`${basePath(projectId, testCaseId)}/${environmentId}`, { method: 'DELETE' })
}
