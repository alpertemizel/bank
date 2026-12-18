// Backend'deki /api/audit-events (denetim kaydı) uç noktasıyla konuşan fonksiyonlar.
import { request } from './client'

export type AuditAction =
  | 'CREATE'
  | 'UPDATE'
  | 'DELETE'
  | 'IMPORT'
  | 'CREDENTIAL_SET'
  | 'CREDENTIAL_DELETE'
  | 'RUN'
  | 'SEND'
  | 'PURGE'
  | 'CANCEL'
  | 'LOGIN'
  | 'LOGIN_FAILED'
  | 'PASSWORD_CHANGE'

export type AuditTargetType =
  | 'PROJECT'
  | 'ENVIRONMENT'
  | 'API_SPEC'
  | 'TEST_CASE'
  | 'SCENARIO'
  | 'TEST_SUITE'
  | 'EXPLORER_REQUEST'
  | 'RUN_HISTORY'
  | 'REGRESSION_BASELINE'
  | 'SCHEDULE'
  | 'DATASET'
  | 'USER'
  | 'MEMBER'
  | 'API_TOKEN'

// projectId: proje sonradan silinmiş olabilir; o zaman proje listesinde karşılığı bulunmaz.
export type AuditEvent = {
  id: number
  occurredAt: string
  actor: string
  projectId: number | null
  action: AuditAction
  targetType: AuditTargetType
  targetId: number | null
  targetName: string | null
  details: string | null
}

export type AuditPage = {
  items: AuditEvent[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export function listAuditEvents(projectId: number | null, page: number): Promise<AuditPage> {
  const params = new URLSearchParams({ page: String(page) })
  if (projectId !== null) params.set('projectId', String(projectId))
  return request<AuditPage>(`/api/audit-events?${params}`)
}
