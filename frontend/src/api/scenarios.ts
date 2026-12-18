// Backend'deki /api/scenarios uç noktalarıyla konuşan fonksiyonlar.
// Senaryolar projeye bağlı değil: adımlar farklı projelerin (mikroservislerin) testleri olabilir.
import { request } from './client'
import type { DatasetRef } from './datasets'
import type { EnvironmentChoice } from './environments'
import type { ProjectRef } from './projects'
import type { RunStarted } from './runs'
import type { TestRunResponse } from './testCases'

// Adımın türü (V20, V22): test (HTTP isteği), bekleme, değişken atama ya da sorgula (testi koşul sağlanana kadar
// tekrar çalıştırır).
export type StepType = 'REQUEST' | 'DELAY' | 'SET_VARIABLE' | 'POLL'

// Adımın bölümü (V23): ana adım ya da temizlik adımı. Temizlik adımları listenin sonunda durur ve ana adımlar nasıl
// biterse bitsin (geçti, kaldı, belirsiz, süre doldu) çalışır; Java'daki finally bloğu gibi. Kalırsa senaryonun
// sonucu değişmez, yalnızca uyarı verilir.
export type StepPhase = 'MAIN' | 'CLEANUP'

// Test çalıştıran adım mı (testCaseId dolu)? Test adımı ve sorgula adımı.
export function runsTest(type: StepType): boolean {
  return type === 'REQUEST' || type === 'POLL'
}

// "Değişken ata" adımında bir atama: formülün sonucu bu ada yazılır.
export type Assignment = { name: string; formula: string }

// Adım girdisi eşlemesi (Faz 7): testin {{name}} değişkenine bu adımda verilecek değer, bir şablon:
// "{{steps.hesaplar.accountId}}", "{{data.hesap}}" ya da sabit "ACC-1001". Yalnızca o adımda geçerli.
export type StepInput = { name: string; value: string }

// Senaryonun bir adımı. position 1'den başlar.
// key: adımın anahtarı; sonraki adımlar bu adımın çıktılarını {{steps.key.ad}} ile kullanır.
// Test alanları (testCaseId … projectName) yalnızca test çalıştıran adımda (REQUEST, POLL) dolu; delayMs yalnızca
// DELAY'de, assignments yalnızca SET_VARIABLE'da, sorgulama alanları yalnızca POLL'da.
export type ScenarioStep = {
  position: number
  key: string
  type: StepType
  phase: StepPhase
  // Verilen görünen ad; verilmediyse null
  name: string | null
  // Ekranda gösterilecek ad: verilen ad, yoksa testin adı ya da "Bekle" / "Değişken ata"
  displayName: string
  // Koşul formülü; null: adım her zaman çalışır
  condition: string | null
  testCaseId: number | null
  testCaseName: string | null
  method: string | null
  path: string | null
  projectId: number | null
  projectName: string | null
  delayMs: number | null
  assignments: Assignment[] | null
  // Sorgula adımı: koşul doğru olunca durur; sorgular arası bekleme ve en uzun toplam süre (ms)
  untilCondition: string | null
  pollIntervalMs: number | null
  pollTimeoutMs: number | null
  // Sonraki adımlara verdiği değerlerin adları: test adımında httpStatus ve yanıttan çektikleri,
  // atama adımında atadıkları
  outputs: string[]
  // Test adımında girdi eşlemeleri (Faz 7); yoksa boş
  inputs: StepInput[]
}

// Bekleme adımının üst sınırı; backend StepRules.MAX_DELAY_MS ile aynı.
export const MAX_DELAY_MS = 60_000

// Sorgula adımının sınırları (backend StepRules ile aynı): aralık 1–60 sn, en uzun süre en fazla 5 dk.
export const MIN_POLL_INTERVAL_MS = 1_000
export const MAX_POLL_INTERVAL_MS = 60_000
export const MAX_POLL_TIMEOUT_MS = 300_000

export type Scenario = {
  id: number
  name: string
  description: string | null
  // Adımlarda geçen projeler, ilk geçtikleri sırayla. Çalıştırırken her biri için bir ortam seçilir.
  projects: ProjectRef[]
  steps: ScenarioStep[]
  // Varsayılan başlangıç değişkenleri; çalıştırırken girilen değer bunların üzerine yazar.
  defaultVariables: Record<string, string>
  // Çalıştırırken dışarıdan verilmesi gereken değişkenler: adımlarda kullanılıp önceki adımlarca çekilmeyenler.
  // Varsayılanı olmayan biri boş kalırsa backend senaryoyu başlatmaz (400).
  inputVariables: string[]
  // Bağlı veri seti; bağlıysa senaryo her satır için bir kez çalışır. Yoksa null.
  dataset: DatasetRef | null
  // Adımların {{data.x}} ile kullandığı sütunlar; bağlı veri setinde hepsi olmalı.
  dataColumns: string[]
  createdAt: string
  updatedAt: string
}

// Kaydederken adımlar çalışma sırasıyla. Anahtar boşsa backend testin / adımın adından üretir. Her tür yalnızca
// kendi alanını kullanır (REQUEST: testCaseId, DELAY: delayMs, SET_VARIABLE: assignments, POLL: testCaseId ve
// sorgulama alanları). condition boşsa (null) adım her zaman çalışır.
export type ScenarioStepRequest = {
  type: StepType
  // Ana adımlar önce, temizlik adımları en sonda olmalı (backend de 400 ile denetler).
  phase: StepPhase
  key: string
  name: string | null
  condition: string | null
  testCaseId: number | null
  delayMs: number | null
  assignments: Assignment[] | null
  untilCondition: string | null
  pollIntervalMs: number | null
  pollTimeoutMs: number | null
  // Yalnızca test adımında; boşsa null
  inputs: StepInput[] | null
}

export type ScenarioRequest = {
  name: string
  description: string | null
  steps: ScenarioStepRequest[]
  // Düz metin saklanır: adı token/şifre gibi olan değişken kabul edilmez.
  defaultVariables: Record<string, string>
  datasetId: number | null
}

// SKIPPED: adım hiç çalıştırılmadı (result null): önceki bir adım kaldı, süre sınırı doldu ya da adımın koşulu
// sağlanmadı (message hangisi olduğunu söyler). Koşulla atlanan adım senaryoyu kaldırmaz.
// AMBIGUOUS: veriyi değiştiren istek yanıtsız kaldı, işlemin yapılıp yapılmadığı bilinmiyor; kalan sayılır, senaryo durur.
export type StepStatus = 'PASSED' | 'FAILED' | 'SKIPPED' | 'AMBIGUOUS'

// "Değişken ata" adımında bir atamanın sonucu. Değerler maskeli (sır adlı değişkende "****").
// Test adımında (Faz 7) aynı biçimde girdi eşlemeleri: formula şablon, calculation null, value doldurulmuş hali.
export type AssignedVariable = {
  name: string
  formula: string
  // Formülün değerleri yazılmış hali: "1000.00 - 150"; girdi eşlemesinde null
  calculation: string | null
  // Sonuç; hesaplanamadıysa null
  value: string | null
  error: string | null
}

export type ScenarioStepResult = {
  position: number
  // Adımın anahtarı; Faz 2 öncesi geçmiş kayıtlarında yok.
  key?: string | null
  // Faz 3b öncesi kayıtlarda yok (hepsi test adımıydı).
  type?: StepType | null
  // Faz 4c öncesi kayıtlarda yok (hepsi ana adımdı).
  phase?: StepPhase | null
  name?: string | null
  testCaseId: number | null
  testCaseName: string | null
  // Eski (çok projeli düzen öncesi) kayıtlarda yok; bu yüzden "?".
  projectId?: number | null
  projectName?: string | null
  status: StepStatus
  // Koşul ve değerleri yazılmış hali ("{{data.tip}} == 'EFT' → FAST == 'EFT'"); koşulsuz adımda yok.
  condition?: string | null
  // Durumun açıklaması: "Koşul sağlanmadı…", "2000 ms beklendi.", hesap hatası…
  message?: string | null
  // Bekleme ve atama adımının süresi
  durationMs?: number | null
  // "Değişken ata" adımının atadıkları
  variables?: AssignedVariable[] | null
  // Test sonucu; sorgula adımında SON sorgunun sonucu
  result: TestRunResponse | null
  // Sorgula adımının sorguları (Faz 4b); diğer adımlarda ve eski kayıtlarda yok
  poll?: PollSummary | null
}

// Sorgula adımının özeti. Yalnızca son sorgunun yanıtı tam saklanır; öncekilerden kısa bir satır kalır, en fazla
// son 20'si (count bundan büyük olabilir).
export type PollSummary = {
  until: string
  satisfied: boolean
  count: number
  attempts: PollAttempt[]
}

export type PollAttempt = {
  number: number
  // Yanıtın durum kodu; istek gönderilemediyse null
  httpStatus: number | null
  durationMs: number
  // Koşulun değerleri yazılmış hali, maskeli: "PENDING == 'COMPLETED'"
  values: string | null
  holds: boolean
  // Koşul hesaplanamadıysa (ör. yanıtta henüz alan yok) ya da istek gönderilemediyse nedeni
  error: string | null
}

export type ScenarioRunResponse = {
  scenarioId: number
  scenarioName: string
  // Proje başına seçilen ortamlar. Eski kayıtlarda bunun yerine tek bir environmentName var.
  environments?: EnvironmentChoice[]
  environmentName?: string
  startedAt: string
  durationMs: number
  passed: boolean
  passedSteps: number
  totalSteps: number
  // Süre sınırı gibi bir sınır yüzünden erken durduysa nedeni; eski geçmiş kayıtlarında yok.
  stopReason?: string | null
  // Temizlik tamamlanamadıysa uyarı ("test verisi kalmış olabilir"). Senaryonun sonucunu değiştirmez; geçen ve toplam
  // adım sayıları yalnızca ana adımları sayar. Eski kayıtlarda yok.
  cleanupWarning?: string | null
  // Veri setli çalıştırmada boş; adımlar iterasyonların içinde.
  steps: ScenarioStepResult[]
  // Geçmişteki kaydın numarası; yalnızca çalıştırma yanıtında dolu.
  runId?: number | null
  // Veri setli çalıştırma (eski kayıtlarda bu alanlar yok). Veri seti yoksa null.
  dataset?: DatasetRef | null
  passedIterations?: number | null
  totalIterations?: number | null
  iterations?: IterationResult[] | null
}

// Veri setinin bir satırıyla yapılan çalıştırma. SKIPPED: süre sınırı dolduğu için hiç başlamadı.
export type IterationResult = {
  index: number // 1'den başlayan satır numarası
  data: Record<string, string>
  status: StepStatus
  passedSteps: number
  durationMs: number
  // false: adımların istek/yanıt gövdeleri saklanmadı (yalnızca durum, süre, doğrulamalar). Çok satırlı
  // çalıştırmalarda ilk 20 iterasyon ve sonrasında kalan ilk 20 iterasyon ayrıntılı saklanır.
  detailed: boolean
  // Ana adımlar, sonra temizlik adımları; passedSteps yalnızca ana adımları sayar.
  steps: ScenarioStepResult[]
  // Bu iterasyonun temizliği tamamlanamadıysa uyarı; yoksa null (eski kayıtlarda yok).
  cleanupWarning?: string | null
}

// Özet sayılar: veri setinde iterasyon, yoksa adım ("8/10 iterasyon", "3/3 adım").
export function runCounts(result: ScenarioRunResponse): { passed: number; total: number; unit: string } {
  if (result.iterations) {
    return { passed: result.passedIterations ?? 0, total: result.totalIterations ?? 0, unit: 'iterasyon' }
  }
  return { passed: result.passedSteps, total: result.totalSteps, unit: 'adım' }
}

// Proje id'si → ortam id'si. JSON'da nesne anahtarları metindir: {"3": 7, "5": 9}.
export type EnvironmentMap = Record<number, number>

const BASE = '/api/scenarios'

export function listScenarios(): Promise<Scenario[]> {
  return request<Scenario[]>(BASE)
}

// Tek senaryo (tasarımcı düzenlemek için açar).
export function getScenario(id: number): Promise<Scenario> {
  return request<Scenario>(`${BASE}/${id}`)
}

export function createScenario(body: ScenarioRequest): Promise<Scenario> {
  return request<Scenario>(BASE, { method: 'POST', body: JSON.stringify(body) })
}

export function updateScenario(id: number, body: ScenarioRequest): Promise<Scenario> {
  return request<Scenario>(`${BASE}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteScenario(id: number): Promise<void> {
  return request<void>(`${BASE}/${id}`, { method: 'DELETE' })
}

// Senaryoyu arka planda başlatır (Faz 6a): beklemeden çalıştırma numarası döner. Sonuç waitForRun(runId) ile alınır;
// bu sırada ilerleme görünür ve "İptal" edilebilir. Doğrulama hataları (eksik ortam, 429) yine burada hata olur.
export function startScenario(
  id: number,
  environments: EnvironmentMap,
  variables: Record<string, string>,
): Promise<RunStarted> {
  return request<RunStarted>(`${BASE}/${id}/run?async=true`, {
    method: 'POST',
    body: JSON.stringify({ environments, variables }),
  })
}
