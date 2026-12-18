// Senaryo tasarımcısının (Faz 7) veri modeli: ekrandaki adım, kayıtlı senaryodan ekrana ve ekrandan kayda dönüşüm,
// adım sorunları. Ekran bileşenleri (palet, akış, ayar paneli) yalnızca bunu kullanır; kurallar tek yerde dursun.
//
// Kurallar backend'deki StepRules ve ScenarioService ile aynı: kullanıcı hatayı Kaydet'e basmadan görsün diye burada
// da hesaplanıyor. Backend kaydederken yine denetler (400).
import {
  MAX_DELAY_MS,
  MAX_POLL_INTERVAL_MS,
  MAX_POLL_TIMEOUT_MS,
  MIN_POLL_INTERVAL_MS,
  runsTest,
  type Assignment,
  type Scenario,
  type ScenarioStepRequest,
  type StepInput,
  type StepPhase,
  type StepType,
} from '../../api/scenarios'
import { isSafeMethod, type TestCase } from '../../api/testCases'
import { NAME_PATTERN, stepRefProblems, variablesBefore, type FlowStep } from '../runVariables'

// Ekrandaki bir adım. Her tür yalnızca kendi alanını kullanır; diğerleri boş kalır.
export type DesignStep = {
  // Ekranda adımı tanımak için (sürükle-bırak, seçim). Kaydedilmez; anahtar değişse de sabit kalır.
  uid: string
  type: StepType
  // Ana adım ya da temizlik adımı; listede önce ana adımlar, sonra temizlik adımları durur.
  phase: StepPhase
  key: string
  testCaseId: number | null
  // Görünen ad (isteğe bağlı); boşsa testin adı / türün adı
  name: string
  condition: string
  // Kutulardaki metin olarak; kaydederken sayıya çevrilir.
  delayMs: string
  assignments: Assignment[]
  // Sorgula adımı: bitme koşulu; aralık ve en uzun süre saniye olarak
  untilCondition: string
  pollIntervalSec: string
  pollTimeoutSec: string
  // Test adımı: girdi eşlemeleri (testin {{ad}}'ına bu adımda verilecek değer)
  inputs: StepInput[]
}

let uidCounter = 0
function nextUid(): string {
  uidCounter += 1
  return `adim-${uidCounter}`
}

export function newStep(type: StepType, key: string, changes: Partial<DesignStep> = {}): DesignStep {
  return {
    uid: nextUid(),
    type,
    phase: 'MAIN',
    key,
    testCaseId: null,
    name: '',
    condition: '',
    delayMs: '',
    assignments: [],
    untilCondition: '',
    pollIntervalSec: '',
    pollTimeoutSec: '',
    inputs: [],
    ...changes,
  }
}

// Kayıtlı senaryonun adımları → ekran.
export function fromScenario(scenario: Scenario): DesignStep[] {
  return scenario.steps.map((s) =>
    newStep(s.type, s.key, {
      phase: s.phase,
      testCaseId: s.testCaseId,
      name: s.name ?? '',
      condition: s.condition ?? '',
      delayMs: s.delayMs?.toString() ?? '',
      assignments: s.assignments ?? [],
      untilCondition: s.untilCondition ?? '',
      pollIntervalSec: s.pollIntervalMs === null ? '' : String(s.pollIntervalMs / 1000),
      pollTimeoutSec: s.pollTimeoutMs === null ? '' : String(s.pollTimeoutMs / 1000),
      inputs: s.inputs ?? [],
    }),
  )
}

// Ekran → kayıt isteği. Her tür yalnızca kendi alanını gönderir; boş ad ve boş koşul null.
export function toRequest(s: DesignStep): ScenarioStepRequest {
  const test = runsTest(s.type)
  return {
    type: s.type,
    phase: s.phase,
    key: s.key,
    name: s.name.trim() === '' ? null : s.name.trim(),
    condition: s.condition.trim() === '' ? null : s.condition.trim(),
    testCaseId: test ? s.testCaseId : null,
    delayMs: s.type === 'DELAY' ? Number(s.delayMs) : null,
    assignments:
      s.type === 'SET_VARIABLE' ? s.assignments.map((a) => ({ name: a.name.trim(), formula: a.formula.trim() })) : null,
    // Saniye → ms. Math.round: 1.5 sn gibi değerlerde kayan nokta artığı kalmasın (1500.0000001).
    untilCondition: s.type === 'POLL' ? s.untilCondition.trim() : null,
    pollIntervalMs: s.type === 'POLL' ? Math.round(Number(s.pollIntervalSec) * 1000) : null,
    pollTimeoutMs: s.type === 'POLL' ? Math.round(Number(s.pollTimeoutSec) * 1000) : null,
    inputs: test && s.inputs.length > 0 ? s.inputs.map((i) => ({ name: i.name, value: i.value.trim() })) : null,
  }
}

// Değişken hesapları için adımın görünümü (runVariables).
export function toFlowSteps(steps: DesignStep[], testCaseById: Map<number, TestCase>): FlowStep[] {
  return steps.map((s) => ({
    key: s.key,
    type: s.type,
    condition: s.condition,
    untilCondition: s.untilCondition,
    testCase: s.testCaseId === null ? null : testCaseById.get(s.testCaseId) ?? null,
    assignments: s.assignments,
    inputs: runsTest(s.type) ? s.inputs : [],
  }))
}

// Adımların sorunları, adım başına: anahtar, türün alanları, başvurular ve girdi eşlemeleri.
export function stepProblems(steps: DesignStep[], flowSteps: FlowStep[], testCaseById: Map<number, TestCase>): string[][] {
  const keyCounts = new Map<string, number>()
  steps.forEach((s) => keyCounts.set(s.key.toLowerCase(), (keyCounts.get(s.key.toLowerCase()) ?? 0) + 1))
  const refProblems = stepRefProblems(flowSteps)
  return steps.map((s, i) => {
    const problems: string[] = []
    if (!NAME_PATTERN.test(s.key)) {
      problems.push('Anahtar harf ya da _ ile başlamalı; yalnızca İngilizce harf, rakam ve _ içermeli.')
    } else if ((keyCounts.get(s.key.toLowerCase()) ?? 0) > 1) {
      problems.push('Bu anahtar başka bir adımda da var.')
    }
    if (runsTest(s.type) && s.testCaseId !== null && !testCaseById.has(s.testCaseId)) {
      problems.push('Adımın testi bulunamadı (silinmiş olabilir).')
    }
    if (s.type === 'DELAY') {
      const ms = Number(s.delayMs)
      if (!Number.isInteger(ms) || ms < 1 || ms > MAX_DELAY_MS) {
        problems.push(`Bekleme süresi 1 ile ${MAX_DELAY_MS} ms (60 sn) arasında bir tamsayı olmalı.`)
      }
    }
    if (s.type === 'SET_VARIABLE') {
      if (s.assignments.length === 0) problems.push('En az bir değişken atayın.')
      const seen = new Set<string>()
      for (const a of s.assignments) {
        const name = a.name.trim()
        if (name === '') {
          problems.push('Atanacak değişkenin adını yazın.')
        } else if (!NAME_PATTERN.test(name)) {
          problems.push(`Geçersiz değişken adı '${name}': harf ya da _ ile başlamalı; harf, rakam ve _ içerebilir.`)
        } else if (seen.has(name)) {
          problems.push(`'${name}' iki kez atanmış.`)
        } else if (a.formula.trim() === '') {
          problems.push(`'${name}' için formül yazın.`)
        }
        seen.add(name)
      }
    }
    if (s.type === 'POLL') {
      const testCase = s.testCaseId === null ? undefined : testCaseById.get(s.testCaseId)
      if (testCase && !isSafeMethod(testCase.method)) {
        problems.push(`Sorgula yalnızca GET, HEAD ve OPTIONS testleriyle kullanılabilir; bu test ${testCase.method}.`)
      }
      if (s.untilCondition.trim() === '') problems.push('Sorgulamanın bitme koşulunu yazın.')
      // Boş kutu Number('') = 0 olur; aralık kuralına takılır.
      const intervalMs = Number(s.pollIntervalSec) * 1000
      const timeoutMs = Number(s.pollTimeoutSec) * 1000
      if (!(intervalMs >= MIN_POLL_INTERVAL_MS && intervalMs <= MAX_POLL_INTERVAL_MS)) {
        problems.push('Sorgular arası bekleme 1 ile 60 sn arasında olmalı.')
      } else if (!(timeoutMs >= intervalMs && timeoutMs <= MAX_POLL_TIMEOUT_MS)) {
        problems.push(`En uzun süre ${s.pollIntervalSec} sn (bekleme) ile 300 sn (5 dk) arasında olmalı.`)
      }
    }
    return [...problems, ...(refProblems[i] ?? [])]
  })
}

// i. adımda kullanılabilecek değişkenler ({{ }} olmadan): veri seti sütunları, önceki adımların çıktıları,
// varsayılan değişkenler ve (veri setliyse) iterasyon numarası.
export function variablesForStep(
  flowSteps: FlowStep[],
  index: number,
  dataColumns: string[],
  defaultNames: string[],
  hasDataset: boolean,
): string[] {
  return [
    ...new Set([
      ...dataColumns.map((c) => `data.${c}`),
      ...variablesBefore(flowSteps, index),
      ...defaultNames,
      ...(hasDataset ? ['run.iteration'] : []),
    ]),
  ]
}

// Koşul kutusunun hazır örnekleri: veri setinin ilk sütunu ve önceki test adımının anahtarıyla.
export function conditionExamples(firstColumn: string | undefined, previousRequestKey: string | undefined): string[] {
  return [
    `{{data.${firstColumn ?? 'tip'}}} == 'EFT'`,
    `{{steps.${previousRequestKey ?? 'adim'}.httpStatus}} == 200`,
    "{{data.tutar}} > 1000 && {{data.kanal}} != 'MOBIL'",
  ]
}

// Sorgulamanın bitme koşulu için hazır örnekler: adımın kendi çıktılarıyla (testin çektiği ilk değişken).
export function pollExamples(key: string, testCase: TestCase | undefined): string[] {
  const field = testCase?.extractions[0]?.variable ?? 'status'
  return [
    `{{steps.${key}.${field}}} == 'COMPLETED'`,
    `{{steps.${key}.httpStatus}} == 200`,
    `{{steps.${key}.${field}}} != 'PENDING'`,
  ]
}

export const ASSIGNMENT_EXAMPLES = ['{{steps.once.bakiye}} - {{data.tutar}}', 'round({{tutar}} * 0.18, 2)', '{{sayac}} + 1']

// Paletten akışa sürüklenen şey. dataTransfer'a JSON olarak yazılır (bkz. DRAG_TYPE).
export type DragItem =
  | { kind: 'test'; testCaseId: number }
  | { kind: 'DELAY' }
  | { kind: 'SET_VARIABLE' }
  // Akıştaki bir adımın yeri değiştiriliyor
  | { kind: 'move'; uid: string }

// Sürüklenen verinin türü: tarayıcı başka bir şey (dosya, metin) bırakılınca bunu taşımaz, akış yok sayar.
export const DRAG_TYPE = 'application/x-testhub-step'

export function readDragItem(event: React.DragEvent): DragItem | null {
  const raw = event.dataTransfer.getData(DRAG_TYPE)
  if (!raw) return null
  try {
    return JSON.parse(raw) as DragItem
  } catch {
    return null
  }
}

// Adımı yeni yerine taşır: phase bölümünde, o bölümün position. sırasına (0'dan). Bölüm değişebilir (ana akıştan
// temizliğe); liste her zaman "önce ana adımlar, sonra temizlik" sırasında kalır.
export function moveStep(steps: DesignStep[], uid: string, phase: StepPhase, position: number): DesignStep[] {
  const moving = steps.find((s) => s.uid === uid)
  if (!moving) return steps
  const rest = steps.filter((s) => s.uid !== uid)
  return insertAt(rest, [{ ...moving, phase }], phase, position)
}

// Adımları phase bölümünün position. sırasına ekler.
export function insertAt(steps: DesignStep[], added: DesignStep[], phase: StepPhase, position: number): DesignStep[] {
  const main = steps.filter((s) => s.phase === 'MAIN')
  const cleanup = steps.filter((s) => s.phase === 'CLEANUP')
  const section = phase === 'MAIN' ? main : cleanup
  const at = Math.max(0, Math.min(position, section.length))
  const withAdded = [...section.slice(0, at), ...added.map((s) => ({ ...s, phase })), ...section.slice(at)]
  return phase === 'MAIN' ? [...withAdded, ...cleanup] : [...main, ...withAdded]
}
