// Backend'deki /api/projects/{projectId}/test-cases uç noktalarıyla konuşan fonksiyonlar.
import { request } from './client'
import type { ExplorerResponse, NameValue } from './explorer'
import type { RegressionResult } from './regression'

// Backend'deki AssertionType / AssertionOperator enum'ları. TypeScript'te "birleşim tipi" (union):
// değişken yalnızca bu metinlerden biri olabilir; yanlış yazarsak derleme hatası verir.
export type AssertionType = 'STATUS' | 'RESPONSE_TIME' | 'HEADER' | 'JSON_PATH' | 'BODY'
export type AssertionOperator =
  | 'EQUALS'
  | 'NOT_EQUALS'
  | 'CONTAINS'
  | 'NOT_CONTAINS'
  | 'EXISTS'
  | 'NOT_EXISTS'
  | 'LESS_THAN'
  | 'GREATER_THAN'
  | 'MATCHES'

// Doğrulama: "yanıtta şu olmalı". target: HEADER'da başlık adı, JSON_PATH'te "$.data.status" gibi yol.
// formula: true ise expected bir formüldür ("{{once}} - {{data.tutar}}"); beklenen değer çalıştırırken hesaplanır.
// "?" isteğe bağlı alan demek: eski kayıtlarda ve formül kullanmayan doğrulamalarda olmayabilir.
export type Assertion = {
  type: AssertionType
  target: string | null
  operator: AssertionOperator
  expected: string | null
  formula?: boolean
}

export type ExtractionSource = 'JSON_PATH' | 'HEADER'

// Yanıttan değer çekip değişkene yazma: sonraki isteklerde {{variable}} olarak kullanılır.
export type Extraction = {
  variable: string
  source: ExtractionSource
  expression: string
  // İsteğe bağlı (Faz 5b-2): değer yanıtta yoksa test kalmaz, değişken boş kalır. Backend kapalıyken alanı
  // hiç göndermez; bu yüzden undefined da "kapalı" demek.
  optional?: boolean
}

// Backend'deki TestCaseRequest record'unun karşılığı. İstek alanları ExplorerRequest ile aynı;
// fark: ortam yok (çalıştırırken seçilir), ad/açıklama ve isteğe bağlı endpoint bağlantısı var.
export type TestCaseRequest = {
  name: string
  description: string | null
  apiEndpointId: number | null
  method: string
  path: string
  pathParams: Record<string, string>
  queryParams: NameValue[]
  headers: NameValue[]
  body: string | null
  assertions: Assertion[]
  extractions: Extraction[]
  // Regresyon kontrolü: açıksa yanıt, bu testin aynı ortamdaki referans yanıtıyla karşılaştırılır.
  regressionEnabled: boolean
  // Karşılaştırmada yok sayılacak alanlar: "$.id", "$.items[*].createdAt" gibi.
  regressionIgnorePaths: string[]
  // Geçici hatada (bağlantı hatası, zaman aşımı, 429, 502-504) kaç kez yeniden gönderilsin. 0 = tekrar denenmez.
  // Yalnızca güvenli metodlarda (SAFE_METHODS) 0'dan büyük olabilir.
  retryAttempts: number
}

// Tekrar deneme kuralları (backend: RetryPolicy).
export const MAX_RETRIES = 3
// Veriyi değiştirmeyen metodlar: tekrar göndermek zarar vermez. POST bir ödeme tekrarlanırsa çift ödeme olur.
export const SAFE_METHODS = ['GET', 'HEAD', 'OPTIONS']

export function isSafeMethod(method: string): boolean {
  return SAFE_METHODS.includes(method.toUpperCase())
}

// Backend'deki TestCaseResponse. "&": TestCaseRequest'in tüm alanları + aşağıdakiler (tip birleştirme).
export type TestCase = TestCaseRequest & {
  id: number
  projectId: number
  createdAt: string
  updatedAt: string
}

// Çalıştırma sonucu (backend'deki TestRunResponse). Değerler backend'de maskelenmiş gelir.
export type AssertionResult = Assertion & {
  passed: boolean
  actual: string | null
  message: string | null
  // Yalnızca formülde: değişkenlerin yerine değerleri yazılmış hali, ör. "1000.00 - 150 - 0.50".
  // expected o zaman hesaplanan sonuçtur ("849.50"). Eski kayıtlarda alan yok.
  calculation?: string | null
}

export type ExtractionResult = Extraction & {
  passed: boolean
  value: string | null
  message: string | null
}

// Bir gönderim denemesi (tekrar deneme açıkken).
export type RunAttempt = {
  number: number
  // Yanıtın durum kodu; yanıt alınamadıysa null (o zaman error dolu).
  status: number | null
  durationMs: number
  error: string | null
  // Bu denemeden ÖNCE beklenen süre; ilk denemede null.
  waitedMs: number | null
  // Bu denemeden sonra neden tekrar denenmediği (Retry-After çok uzun, süre sınırı); yoksa null.
  note: string | null
}

export type TestRunResponse = {
  testCaseId: number
  // Testin projesi. Senaryo/takım adımlarında her adım farklı projeden olabilir; eski kayıtlarda alan yok.
  projectId?: number | null
  testCaseName: string
  environmentId: number
  environmentName: string
  startedAt: string
  passed: boolean
  // BELİRSİZ: veriyi değiştiren istek (POST...) gönderildi ama yanıt gelmedi; işlem yapılmış da olabilir, yapılmamış
  // da. passed false'tur (kalan sayılır), ekranda turuncu gösterilir. Faz 4a öncesi kayıtlarda alan yok.
  ambiguous?: boolean
  // İstek hiç gönderilemediyse nedeni (tanımsız değişken, bağlantı hatası...); o zaman exchange null.
  error: string | null
  exchange: ExplorerResponse | null
  assertions: AssertionResult[]
  extractions: ExtractionResult[]
  // Regresyon kontrolü kapalıysa null.
  regression: RegressionResult | null
  // İstek birden çok kez gönderildiyse (ya da tekrar denenmeme nedeni varsa) denemeler; yoksa null/yok.
  attempts?: RunAttempt[] | null
  // Geçmiş kaydının id'si; yalnızca test tek başına çalıştırıldığında dolu (senaryo/takım adımında null).
  runId: number | null
}

function basePath(projectId: number): string {
  return `/api/projects/${projectId}/test-cases`
}

export function listTestCases(projectId: number): Promise<TestCase[]> {
  return request<TestCase[]>(basePath(projectId))
}

export function createTestCase(projectId: number, body: TestCaseRequest): Promise<TestCase> {
  return request<TestCase>(basePath(projectId), { method: 'POST', body: JSON.stringify(body) })
}

export function updateTestCase(projectId: number, id: number, body: TestCaseRequest): Promise<TestCase> {
  return request<TestCase>(`${basePath(projectId)}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteTestCase(projectId: number, id: number): Promise<void> {
  return request<void>(`${basePath(projectId)}/${id}`, { method: 'DELETE' })
}

export function runTestCase(
  projectId: number,
  id: number,
  environmentId: number,
  variables: Record<string, string>,
): Promise<TestRunResponse> {
  return request<TestRunResponse>(`${basePath(projectId)}/${id}/run`, {
    method: 'POST',
    body: JSON.stringify({ environmentId, variables }),
  })
}
