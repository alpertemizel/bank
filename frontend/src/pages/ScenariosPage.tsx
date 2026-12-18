import { ArrowDown, ArrowUp, Eraser, GitBranch, Play, Plus, RefreshCw, Timer, TriangleAlert, Variable, X } from 'lucide-react'
import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import { listDatasets, type DatasetSummary } from '../api/datasets'
import type { NameValue } from '../api/explorer'
import {
  createScenario,
  deleteScenario,
  listScenarios,
  runCounts,
  MAX_DELAY_MS,
  MAX_POLL_INTERVAL_MS,
  MAX_POLL_TIMEOUT_MS,
  MIN_POLL_INTERVAL_MS,
  runsTest,
  startScenario,
  updateScenario,
  type Assignment,
  type EnvironmentMap,
  type Scenario,
  type ScenarioRunResponse,
  type ScenarioStepRequest,
  type StepPhase,
  type StepType,
} from '../api/scenarios'
import { isSafeMethod, type TestCase } from '../api/testCases'
import { resolveEnvironments } from '../components/EnvironmentMapPicker'
import DefaultVariablesEditor from '../components/DefaultVariablesEditor'
import FormulaInput from '../components/FormulaInput'
import ScenarioRunResult from '../components/ScenarioRunResult'
import { missingResultMessage } from '../api/runs'
import { progressText, useBackgroundRun } from '../components/useBackgroundRun'
import RunningControls from '../components/RunningControls'
import StepProject from '../components/StepProject'
import TestPicker from '../components/TestPicker'
import { methodBadgeClass } from '../components/methodBadge'
import { useWorkspace } from '../components/useWorkspace'
import {
  keyFromName,
  missingDefaults,
  NAME_PATTERN,
  scenarioDataColumns,
  scenarioInputs,
  stepOutputs,
  stepRefProblems,
  syncRequiredRows,
  toRecord,
  toRows,
  uniqueKey,
  variablesBefore,
  type FlowStep,
} from '../components/runVariables'
import RowEnvironmentSelect from '../components/RowEnvironmentSelect'

// "/scenarios": senaryolar. Testleri sıraya dizip tek seferde çalıştırır. Bir adımın yanıtından çekilen
// değişken (accessToken, paymentId...) sonraki adımlarda {{ad}} ile kullanılır. Bir adım kalırsa senaryo durur.
//
// Adımlar farklı API'lerden (mikroservislerden) olabilir: ör. Auth'tan token al → PayHub'da ödeme yap.
// Çalıştırırken senaryodaki her proje için ayrı bir ortam seçilir.
//
// Senaryoya bir veri seti bağlanabilir: o zaman senaryo veri setinin her satırı için bir kez çalışır (iterasyon) ve
// adımlar satırın değerlerini {{data.sutunAdi}} ile kullanır.
//
// Form tek: editingId === null → yeni senaryo, sayı → o senaryoyu düzenliyor.
//
// Her adımın bir ANAHTARI var ("login", "pay"): sonraki adımlar o adımın yanıttan çektiklerini
// {{steps.login.accessToken}} ile kullanır. Anahtar test eklenince testin adından önerilir, değiştirilebilir.
//
// Adım türleri (Faz 3b): test (HTTP isteği), "Bekle" (asenkron işlem sonuçlansın diye en fazla 60 sn) ve
// "Değişken ata" (formülle değer hesaplar: beklenenBakiye = önceki − tutar). Her adıma bir KOŞUL eklenebilir:
// koşul yanlışsa adım atlanır, senaryo sürer ({{data.tip}} == 'EFT' ise EFT adımı çalışsın gibi).
//
// Sorgula (Faz 4b): GET test adımı ↻ düğmesiyle "koşul sağlanana kadar tekrarla" adımına çevrilir. Asenkron
// işlemler için: ödemenin durumu COMPLETED olana kadar her 2 sn sor, en fazla 30 sn. Sabit "Bekle"den farkı,
// işlem ne zaman biterse o zaman devam etmesi.
//
// Temizlik (Faz 4c): formun "Temizlik" bölümündeki adımlar, ana adımlar nasıl biterse bitsin en sonda çalışır
// (Java'daki finally gibi); ör. senaryonun oluşturduğu test kaydını siler. Ana adımlar her zaman temizlikten önce
// durur: adımlar kendi bölümlerinde eklenir ve yalnızca bölümlerinin içinde taşınır.

// Formdaki bir adım. Her tür yalnızca kendi alanını kullanır; tür değişmediği için diğerleri boş kalır.
type FormStep = {
  type: StepType
  // Ana adım ya da temizlik adımı; listede önce ana adımlar, sonra temizlik adımları durur.
  phase: StepPhase
  key: string
  testCaseId: number | null
  // Görünen ad (isteğe bağlı; formda yalnızca "değişken ata" adımında soruluyor)
  name: string
  condition: string
  // Koşul kutusu açık mı: koşul yazılmamışken de açılabilir, boş koşul "her zaman çalışır" demek.
  showCondition: boolean
  // Kutudaki metin olarak; kaydederken sayıya çevrilir.
  delayMs: string
  assignments: Assignment[]
  // Sorgula adımı: bitme koşulu; aralık ve en uzun süre saniye olarak (kutudaki metin, kaydederken ms'ye çevrilir)
  untilCondition: string
  pollIntervalSec: string
  pollTimeoutSec: string
}

function newStep(type: StepType, key: string, changes: Partial<FormStep> = {}): FormStep {
  return {
    type,
    phase: 'MAIN',
    key,
    testCaseId: null,
    name: '',
    condition: '',
    showCondition: false,
    delayMs: '',
    assignments: [],
    untilCondition: '',
    pollIntervalSec: '',
    pollTimeoutSec: '',
    ...changes,
  }
}

// Koşul kutusunun hazır örnekleri: veri setinin ilk sütunu ve önceki test adımının anahtarıyla.
function conditionExamples(firstColumn: string | undefined, previousRequestKey: string | undefined): string[] {
  return [
    `{{data.${firstColumn ?? 'tip'}}} == 'EFT'`,
    `{{steps.${previousRequestKey ?? 'adim'}.httpStatus}} == 200`,
    "{{data.tutar}} > 1000 && {{data.kanal}} != 'MOBIL'",
  ]
}

// Sorgulamanın bitme koşulu için hazır örnekler: adımın kendi çıktılarıyla (testin çektiği ilk değişken).
function pollExamples(key: string, testCase: TestCase | undefined): string[] {
  const field = testCase?.extractions[0]?.variable ?? 'status'
  return [
    `{{steps.${key}.${field}}} == 'COMPLETED'`,
    `{{steps.${key}.httpStatus}} == 200`,
    `{{steps.${key}.${field}}} != 'PENDING'`,
  ]
}

const ASSIGNMENT_EXAMPLES = ['{{steps.once.bakiye}} - {{data.tutar}}', 'round({{tutar}} * 0.18, 2)', '{{sayac}} + 1']

export default function ScenariosPage() {
  const workspace = useWorkspace()
  const [scenarios, setScenarios] = useState<Scenario[]>([])
  const [datasets, setDatasets] = useState<DatasetSummary[]>([])
  const [error, setError] = useState<string | null>(null)

  // Form
  const [formOpen, setFormOpen] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [steps, setSteps] = useState<FormStep[]>([])
  const [defaults, setDefaults] = useState<NameValue[]>([])
  const [datasetId, setDatasetId] = useState<number | null>(null)
  const [saving, setSaving] = useState(false)

  // Çalıştırma: Çalıştır'a basınca doğrudan çalışır. Ortam satırdan seçilir, değişkenler senaryonun varsayılanlarıdır.
  // environments: senaryo id → (proje id → ortam id). Seçim yapılmamış projede projenin ilk ortamı kullanılır.
  const [environments, setEnvironments] = useState<Record<number, EnvironmentMap>>({})
  // Çalıştırma arka planda sürer (Faz 6a); background.live o an izlenen çalıştırma (ilerleme, iptal).
  const background = useBackgroundRun()
  const runningId = background.live?.targetId ?? null
  const [lastResults, setLastResults] = useState<Record<number, ScenarioRunResponse>>({})
  const [shownResultId, setShownResultId] = useState<number | null>(null)

  const shownResult = shownResultId === null ? null : lastResults[shownResultId] ?? null

  // Testi id'sinden bulmak için: tüm projelerin testlerini tek bir Map'te topluyoruz (Java'daki HashMap gibi).
  // useMemo: harita yalnızca testler değişince yeniden kurulur; her tuş vuruşunda değil.
  const testCaseById = useMemo(
    () => new Map<number, TestCase>(Object.values(workspace.testsByProject).flat().map((tc) => [tc.id, tc])),
    [workspace.testsByProject],
  )
  const projectNameById = new Map(workspace.projects.map((p) => [p.id, p.name]))
  const hasTests = testCaseById.size > 0

  // Formdaki adımların değişken görünümü: hesaplar (istenen değişkenler, sütunlar, başvuru sorunları) bununla.
  // Ana adım sayısı: ilk temizlik adımının sırası da bu (temizlik adımları hep sonda).
  const mainCount = steps.filter((s) => s.phase === 'MAIN').length

  const flowSteps: FlowStep[] = steps.map((s) => ({
    key: s.key,
    type: s.type,
    condition: s.condition,
    untilCondition: s.untilCondition,
    testCase: s.testCaseId === null ? null : testCaseById.get(s.testCaseId) ?? null,
    assignments: s.assignments,
  }))

  // Adımların dışarıdan istediği değişkenler, kaydetmeden canlı hesaplanır (yeni senaryoda da). Önceki bir adımın
  // yanıttan çektiği ya da atadığı değişken (petId, accessToken...) istenmez. Sırlar varsayılan olarak
  // kaydedilemez, listeye girmez.
  const formInputs = scenarioInputs(flowSteps)

  // Adımların sorunları (anahtar, türün alanları, {{steps.anahtar.x}} başvuruları), adım başına. Backend de aynı
  // kuralları denetler (400); burada yazarken gösteriyoruz.
  const keyCounts = new Map<string, number>()
  steps.forEach((s) => keyCounts.set(s.key.toLowerCase(), (keyCounts.get(s.key.toLowerCase()) ?? 0) + 1))
  const refProblems = stepRefProblems(flowSteps)
  const stepProblems = steps.map((s, i) => {
    const problems: string[] = []
    if (!NAME_PATTERN.test(s.key)) {
      problems.push('Anahtar harf ya da _ ile başlamalı; yalnızca İngilizce harf, rakam ve _ içermeli.')
    } else if ((keyCounts.get(s.key.toLowerCase()) ?? 0) > 1) {
      problems.push('Bu anahtar başka bir adımda da var.')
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
  const hasStepProblems = stepProblems.some((p) => p.length > 0)
  // Bekleme ve atama tek başına bir şey test etmez; ortam seçimi de test adımlarının projesinden (backend de 400).
  // Temizlik adımları sayılmaz: senaryonun asıl işi değil.
  const hasRequestStep = steps.some((s) => s.phase === 'MAIN' && runsTest(s.type))

  const takenKeys = () => steps.map((s) => s.key)

  // Eklenen adımlar kendi bölümlerinin sonuna: ana adım temizlik adımlarından önceye, temizlik adımı en sona.
  function withAdded(added: FormStep[], phase: StepPhase): FormStep[] {
    const at = phase === 'MAIN' ? mainCount : steps.length
    return [...steps.slice(0, at), ...added, ...steps.slice(at)]
  }

  // Yeni eklenen testlere anahtar: testin adından, senaryoda olmayan bir anahtar ("tokenAl", "tokenAl2").
  function addSteps(ids: number[], phase: StepPhase) {
    const added: FormStep[] = []
    for (const id of ids) {
      const base = keyFromName(testCaseById.get(id)?.name ?? 'step')
      const key = uniqueKey(base, [...takenKeys(), ...added.map((s) => s.key)])
      added.push(newStep('REQUEST', key, { testCaseId: id, phase }))
    }
    setSteps(withAdded(added, phase))
  }

  function addDelay(phase: StepPhase) {
    setSteps(withAdded([newStep('DELAY', uniqueKey('bekle', takenKeys()), { delayMs: '2000', phase })], phase))
  }

  function addSetVariable(phase: StepPhase) {
    const step = newStep('SET_VARIABLE', uniqueKey('hesapla', takenKeys()), {
      assignments: [{ name: '', formula: '' }],
      phase,
    })
    setSteps(withAdded([step], phase))
  }

  // Test adımını sorgula adımına çevirir ya da geri alır. Açılınca aralık ve süre önerilen değerlerle dolar; bitme
  // koşulunu kullanıcı yazar (örnekler formül kutusunda).
  function togglePoll(index: number) {
    if (steps[index].type === 'POLL') {
      updateStep(index, { type: 'REQUEST', untilCondition: '', pollIntervalSec: '', pollTimeoutSec: '' })
    } else {
      updateStep(index, { type: 'POLL', pollIntervalSec: '2', pollTimeoutSec: '30' })
    }
  }

  // Partial<FormStep>: FormStep'in alanlarından yalnızca verilenler (hepsi isteğe bağlı).
  function updateStep(index: number, changes: Partial<FormStep>) {
    setSteps(steps.map((s, i) => (i === index ? { ...s, ...changes } : s)))
  }

  function updateAssignment(stepIndex: number, assignmentIndex: number, changes: Partial<Assignment>) {
    const step = steps[stepIndex]
    updateStep(stepIndex, {
      assignments: step.assignments.map((a, k) => (k === assignmentIndex ? { ...a, ...changes } : a)),
    })
  }

  const givenDefaults = toRecord(defaults)
  const formMissing = formInputs.filter((name) => givenDefaults[name] === undefined)

  // Adımların {{data.x}} ile kullandığı sütunlar ve seçili veri setinde bulunmayanlar. Backend de aynısını denetler;
  // burada kaydetmeden önce gösteriyoruz.
  const formDataColumns = scenarioDataColumns(flowSteps)
  const formDataset = datasets.find((d) => d.id === datasetId) ?? null

  // Formül kutularının değişken çipleri: veri setinin sütunları, i. adımdan önceki adımların çıktıları ve
  // varsayılan değişkenler. Veri seti seçilmediyse adımların zaten kullandığı sütunlar.
  const dataVariables = (formDataset?.columns ?? formDataColumns).map((c) => `data.${c}`)
  const defaultVariables = defaults.map((r) => r.name.trim()).filter((n) => NAME_PATTERN.test(n))
  function variablesForStep(index: number): string[] {
    return [
      ...new Set([
        ...dataVariables,
        ...variablesBefore(flowSteps, index),
        ...defaultVariables,
        ...(formDataset ? ['run.iteration'] : []),
      ]),
    ]
  }
  function previousRequestKey(index: number): string | undefined {
    return steps.slice(0, index).reverse().find((s) => runsTest(s.type))?.key
  }
  const formMissingColumns = formDataset ? formDataColumns.filter((c) => !formDataset.columns.includes(c)) : []
  const datasetProblem =
    formDataColumns.length > 0 && formDataset === null
      ? 'Adımlar veri seti değişkeni kullanıyor; bir veri seti seçin.'
      : formMissingColumns.length > 0
        ? `Seçili veri setinde şu sütunlar yok: ${formMissingColumns.join(', ')}.`
        : null

  useEffect(() => {
    listScenarios()
      .then(setScenarios)
      .catch((e) => setError(errorMessage(e)))
    listDatasets()
      .then(setDatasets)
      .catch((e) => setError(errorMessage(e)))
  }, [])

  // Adım eklendikçe istenen değişkenler için boş satır açılır (kullanıcı yalnızca değeri yazar); artık istenmeyen boş satır kalkar.
  // formInputs her çizimde yeni bir dizi; içeriği değişince çalışsın diye metin anahtarına bağlıyoruz.
  const formInputsKey = formInputs.join(',')
  useEffect(() => {
    if (!formOpen) return
    setDefaults((rows) => syncRequiredRows(rows, formInputs))
  }, [formOpen, formInputsKey])

  async function refresh() {
    setScenarios(await listScenarios())
  }

  function openNew() {
    setEditingId(null)
    setName('')
    setDescription('')
    setSteps([])
    setDefaults([])
    setDatasetId(null)
    setFormOpen(true)
    setError(null)
  }

  function startEdit(scenario: Scenario) {
    setEditingId(scenario.id)
    setName(scenario.name)
    setDescription(scenario.description ?? '')
    setSteps(
      scenario.steps.map((s) =>
        newStep(s.type, s.key, {
          phase: s.phase,
          testCaseId: s.testCaseId,
          name: s.name ?? '',
          condition: s.condition ?? '',
          showCondition: s.condition !== null,
          delayMs: s.delayMs?.toString() ?? '',
          assignments: s.assignments ?? [],
          untilCondition: s.untilCondition ?? '',
          pollIntervalSec: s.pollIntervalMs === null ? '' : String(s.pollIntervalMs / 1000),
          pollTimeoutSec: s.pollTimeoutMs === null ? '' : String(s.pollTimeoutMs / 1000),
        }),
      ),
    )
    setDefaults(toRows(scenario.defaultVariables))
    setDatasetId(scenario.dataset?.id ?? null)
    setFormOpen(true)
    setError(null)
  }

  function closeForm() {
    setFormOpen(false)
    setEditingId(null)
  }

  // Adımı bir yukarı (-1) ya da aşağı (+1) taşır: iki komşu elemanın yerini değiştirir. Yalnızca kendi bölümünde:
  // ana adım temizliğe, temizlik adımı ana adımların arasına kaymaz.
  function canMove(index: number, direction: -1 | 1): boolean {
    const target = index + direction
    return target >= 0 && target < steps.length && steps[target].phase === steps[index].phase
  }

  function moveStep(index: number, direction: -1 | 1) {
    const target = index + direction
    if (!canMove(index, direction)) return
    const next = [...steps]
    ;[next[index], next[target]] = [next[target], next[index]]
    setSteps(next)
  }

  function removeStep(index: number) {
    setSteps(steps.filter((_, i) => i !== index))
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      const body = {
        name,
        description: description.trim() === '' ? null : description,
        // Her tür yalnızca kendi alanını gönderir; boş ad ve boş koşul null (koşulsuz: her zaman çalışır).
        steps: steps.map(
          (s): ScenarioStepRequest => ({
            type: s.type,
            phase: s.phase,
            key: s.key,
            name: s.name.trim() === '' ? null : s.name.trim(),
            condition: s.condition.trim() === '' ? null : s.condition.trim(),
            testCaseId: runsTest(s.type) ? s.testCaseId : null,
            delayMs: s.type === 'DELAY' ? Number(s.delayMs) : null,
            assignments:
              s.type === 'SET_VARIABLE'
                ? s.assignments.map((a) => ({ name: a.name.trim(), formula: a.formula.trim() }))
                : null,
            // Saniye → ms. Math.round: 1.5 sn gibi değerlerde kayan nokta artığı kalmasın (1500.0000001).
            untilCondition: s.type === 'POLL' ? s.untilCondition.trim() : null,
            pollIntervalMs: s.type === 'POLL' ? Math.round(Number(s.pollIntervalSec) * 1000) : null,
            pollTimeoutMs: s.type === 'POLL' ? Math.round(Number(s.pollTimeoutSec) * 1000) : null,
          }),
        ),
        defaultVariables: toRecord(defaults),
        // Gönderilmezse (null) bağlı veri seti kaldırılır; düzenlerken seçili olanı geri yolluyoruz.
        datasetId,
      }
      if (editingId === null) {
        await createScenario(body)
      } else {
        await updateScenario(editingId, body)
      }
      closeForm()
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  async function handleDelete(scenario: Scenario) {
    if (!confirm(`"${scenario.name}" senaryosu silinsin mi?`)) return
    try {
      await deleteScenario(scenario.id)
      if (editingId === scenario.id) closeForm()
      if (shownResultId === scenario.id) setShownResultId(null)
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  // Çalıştır'a basınca doğrudan çalışır: satırda seçili ortamlar ve senaryonun varsayılan değişkenleri.
  // Değişken gönderilmez ({}); backend senaryonun varsayılanlarını kendisi kullanır.
  // Çalıştırma arka planda başlar; bitene kadar satırda ilerleme ve "İptal" düğmesi görünür. İptal edilen çalıştırmanın
  // o ana kadarki sonucu da gösterilir (kalan adımlar "atlandı", durma nedeni üstte).
  async function handleRun(scenario: Scenario) {
    const chosen = resolveEnvironments(scenario.projects, workspace, environments[scenario.id] ?? {})
    if (chosen === null) return
    setError(null)
    try {
      const detail = await background.run(scenario.id, () => startScenario(scenario.id, chosen, {}))
      if (detail.kind !== 'SCENARIO' || detail.result === null) {
        setError(missingResultMessage(detail.summary))
        return
      }
      // Geçmişe yazılan sonuçta runId yok; ekrandaki bağlantılar için kaydın numarasını ekliyoruz.
      const result = { ...detail.result, runId: detail.summary.id }
      setLastResults((prev) => ({ ...prev, [scenario.id]: result }))
      setShownResultId(scenario.id)
    } catch (e) {
      // Sayfadan çıkılınca izleme durur (AbortError); çalıştırma sunucuda sürer, hata gösterilmez.
      if (e instanceof DOMException && e.name === 'AbortError') return
      setError(errorMessage(e))
    }
  }

  async function handleCancel() {
    try {
      await background.cancel()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  // Formdaki bir adımın satırı. Ana adımlar ve temizlik adımları aynı biçimde çizilir; numara (index + 1) bölümler
  // boyunca sürer, backend'in sonuçtaki "4. adım"ıyla aynı olsun.
  function renderStep(index: number) {
    const step = steps[index]
    const testCase = step.testCaseId === null ? undefined : testCaseById.get(step.testCaseId)
    // Bu adımın sonraki adımlara verdiği değerler: test adımında httpStatus ve yanıttan çektikleri,
    // atama adımında atadıkları.
    const outputs = stepOutputs(flowSteps[index]).map((o) => `{{steps.${step.key}.${o}}}`)
    // Test adımı yalnızca veriyi değiştirmeyen bir istekse sorgula adımına çevrilebilir.
    const canPoll = testCase === undefined || isSafeMethod(testCase.method)
    const problems = stepProblems[index]
    const variables = variablesForStep(index)
    const label = `${index + 1}. adım`
    return (
      // Aynı test iki kez adım olabilir; bu yüzden key'de sıra numarası da var.
      <li key={`${index}-${step.type}-${step.testCaseId}`} className="rounded-md bg-subtle px-3 py-1.5">
        <div className="flex flex-wrap items-center gap-2">
          <span className="w-6 text-sm text-muted">{index + 1}.</span>
          <input
            className={`form-control form-control-sm w-36 font-mono ${problems.length > 0 && !NAME_PATTERN.test(step.key) ? 'is-invalid' : ''}`}
            value={step.key}
            onChange={(e) => updateStep(index, { key: e.target.value.trim() })}
            maxLength={64}
            aria-label={`${label}ın anahtarı`}
            title="Adım anahtarı: sonraki adımlar bu adımın çıktılarını {{steps.anahtar.ad}} ile kullanır"
          />
          {runsTest(step.type) && (
            <>
              {step.type === 'POLL' && (
                <span className="badge badge-subtle-info inline-flex items-center gap-1">
                  <RefreshCw size={12} aria-hidden /> Sorgula
                </span>
              )}
              <StepProject name={testCase && projectNameById.get(testCase.projectId)} />
              {testCase && (
                <span className={`badge font-mono ${methodBadgeClass(testCase.method)}`}>{testCase.method}</span>
              )}
              <span className="font-semibold">{testCase?.name ?? `Test #${step.testCaseId}`}</span>
              {testCase && <code className="truncate text-sm text-muted">{testCase.path}</code>}
            </>
          )}
          {step.type === 'DELAY' && (
            <>
              <span className="badge badge-subtle-info inline-flex items-center gap-1">
                <Timer size={12} aria-hidden /> Bekle
              </span>
              <input
                type="number"
                className="form-control form-control-sm w-28"
                value={step.delayMs}
                onChange={(e) => updateStep(index, { delayMs: e.target.value })}
                min={1}
                max={MAX_DELAY_MS}
                aria-label={`${label}: bekleme süresi (ms)`}
              />
              <span className="text-sm text-muted">ms (en fazla 60 sn)</span>
            </>
          )}
          {step.type === 'SET_VARIABLE' && (
            <>
              <span className="badge badge-subtle-info inline-flex items-center gap-1">
                <Variable size={12} aria-hidden /> Değişken ata
              </span>
              <input
                className="form-control form-control-sm w-48"
                value={step.name}
                onChange={(e) => updateStep(index, { name: e.target.value })}
                maxLength={200}
                placeholder="Ad (isteğe bağlı)"
                aria-label={`${label}: adı`}
              />
            </>
          )}
          <span className="ms-auto flex">
            {runsTest(step.type) && (
              <button
                type="button"
                className={`btn btn-icon btn-sm ${step.type === 'POLL' ? 'text-primary' : ''}`}
                onClick={() => togglePoll(index)}
                // Açık bir sorgulama (test sonradan değişmiş olsa da) her zaman kapatılabilir.
                disabled={step.type === 'REQUEST' && !canPoll}
                aria-pressed={step.type === 'POLL'}
                aria-label={step.type === 'POLL' ? 'Sorgulamayı kaldır' : 'Koşul sağlanana kadar tekrarla'}
                title={
                  step.type === 'POLL'
                    ? 'Sorgulamayı kaldır: adım bir kez çalışır'
                    : canPoll
                      ? 'Koşul sağlanana kadar tekrarla (sorgula): asenkron işlemin bitmesini beklemek için'
                      : 'Yalnızca GET, HEAD ve OPTIONS testleri tekrarlanabilir: veriyi değiştiren istek her seferinde işlemi yeniden yapardı'
                }
              >
                <RefreshCw size={14} />
              </button>
            )}
            <button
              type="button"
              className={`btn btn-icon btn-sm ${step.showCondition ? 'text-primary' : ''}`}
              onClick={() =>
                // Kapatınca koşul da silinir: gizli bir koşul adımı sessizce atlatmasın.
                updateStep(index, step.showCondition
                  ? { showCondition: false, condition: '' }
                  : { showCondition: true })
              }
              aria-pressed={step.showCondition}
              aria-label={step.showCondition ? 'Koşulu kaldır' : 'Koşul ekle'}
              title={step.showCondition ? 'Koşulu kaldır' : 'Koşul ekle: koşul yanlışsa adım atlanır'}
            >
              <GitBranch size={14} />
            </button>
            <button type="button" className="btn btn-icon btn-sm" onClick={() => moveStep(index, -1)}
              disabled={!canMove(index, -1)} aria-label="Yukarı taşı">
              <ArrowUp size={14} />
            </button>
            <button type="button" className="btn btn-icon btn-sm" onClick={() => moveStep(index, 1)}
              disabled={!canMove(index, 1)} aria-label="Aşağı taşı">
              <ArrowDown size={14} />
            </button>
            <button type="button" className="btn btn-icon btn-sm" onClick={() => removeStep(index)}
              aria-label="Adımı çıkar">
              <X size={14} />
            </button>
          </span>
        </div>

        {step.showCondition && (
          <div className="ms-8 mt-1">
            <div className="flex items-start gap-2">
              <span className="w-16 shrink-0 pt-1 text-sm text-muted">Koşul</span>
              <FormulaInput
                className="flex-1"
                value={step.condition}
                onChange={(condition) => updateStep(index, { condition })}
                variables={variables}
                examples={conditionExamples(formDataset?.columns[0] ?? formDataColumns[0], previousRequestKey(index))}
                placeholder="{{data.tip}} == 'EFT'"
                ariaLabel={`${label}: koşul`}
              />
            </div>
            <div className="ms-18 mt-0.5 text-xs text-muted">
              Yalnızca koşul doğruysa çalışır; yanlışsa adım atlanır, senaryo sürer. Boşsa her zaman çalışır.
            </div>
          </div>
        )}

        {step.type === 'POLL' && (
          // Süreler koşul kutusunun ÜSTÜNDE: kutunun açılan öneri penceresi altındakini örter.
          <div className="ms-8 mt-1">
            <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted">
              <span className="w-24 shrink-0">Sorgulama</span>
              <span>Her</span>
              {/* step="any": 1.5 sn gibi değerler de geçerli; yoksa tarayıcı yalnızca tamsayıya izin verir. */}
              <input
                type="number"
                className="form-control form-control-sm w-20"
                value={step.pollIntervalSec}
                onChange={(e) => updateStep(index, { pollIntervalSec: e.target.value })}
                min={1}
                max={60}
                step="any"
                aria-label={`${label}: sorgular arası bekleme (sn)`}
              />
              <span>sn'de bir, en fazla</span>
              <input
                type="number"
                className="form-control form-control-sm w-20"
                value={step.pollTimeoutSec}
                onChange={(e) => updateStep(index, { pollTimeoutSec: e.target.value })}
                min={1}
                max={300}
                step="any"
                aria-label={`${label}: en uzun sorgulama süresi (sn)`}
              />
              <span>sn boyunca</span>
            </div>
            <div className="mt-1 flex items-start gap-2">
              <span className="w-24 shrink-0 pt-1 text-sm text-muted">Bitiş koşulu</span>
              <FormulaInput
                className="flex-1"
                value={step.untilCondition}
                onChange={(untilCondition) => updateStep(index, { untilCondition })}
                // Bitiş koşulu her yanıttan sonra hesaplanır: adımın kendi çıktıları da kullanılabilir.
                variables={[
                  ...new Set([
                    ...variables,
                    ...stepOutputs(flowSteps[index]).map((o) => `steps.${step.key}.${o}`),
                  ]),
                ]}
                examples={pollExamples(step.key, testCase)}
                placeholder={`{{steps.${step.key}.status}} == 'COMPLETED'`}
                ariaLabel={`${label}: sorgulamanın bitiş koşulu`}
              />
            </div>
            <div className="ms-26 mt-0.5 text-xs text-muted">
              Koşul doğru olunca durur ve son yanıtın doğrulamalarına bakılır; süre dolarsa adım kalır.
            </div>
          </div>
        )}

        {step.type === 'SET_VARIABLE' && (
          <div className="ms-8 mt-1 flex flex-col gap-1">
            {step.assignments.map((assignment, k) => (
              <div key={k} className="flex items-start gap-2">
                <input
                  className="form-control form-control-sm w-40 shrink-0 font-mono"
                  value={assignment.name}
                  onChange={(e) => updateAssignment(index, k, { name: e.target.value.trim() })}
                  maxLength={64}
                  placeholder="beklenenBakiye"
                  aria-label={`${label}: ${k + 1}. değişkenin adı`}
                />
                <span className="pt-1 font-mono text-muted">=</span>
                <FormulaInput
                  className="flex-1"
                  value={assignment.formula}
                  onChange={(formula) => updateAssignment(index, k, { formula })}
                  // Aynı adımda önceki atamaların sonucu da {{ad}} ile kullanılabilir.
                  variables={[
                    ...new Set([
                      ...variables,
                      ...step.assignments.slice(0, k).map((a) => a.name.trim()).filter((n) => NAME_PATTERN.test(n)),
                    ]),
                  ]}
                  examples={ASSIGNMENT_EXAMPLES}
                  placeholder="{{steps.once.bakiye}} - {{data.tutar}}"
                  ariaLabel={`${label}: ${k + 1}. değişkenin formülü`}
                />
                <button
                  type="button"
                  className="btn btn-icon btn-sm"
                  onClick={() => updateStep(index, { assignments: step.assignments.filter((_, j) => j !== k) })}
                  aria-label={`${k + 1}. atamayı sil`}
                >
                  <X size={14} />
                </button>
              </div>
            ))}
            <div>
              <button
                type="button"
                className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
                onClick={() => updateStep(index, { assignments: [...step.assignments, { name: '', formula: '' }] })}
                disabled={step.assignments.length >= 20}
              >
                <Plus size={14} /> Atama ekle
              </button>
            </div>
          </div>
        )}

        {outputs.length > 0 && (
          <div className="ms-8 mt-1 text-xs text-muted">
            Sonraki adımlarda: <code>{outputs.join('  ')}</code>
          </div>
        )}
        {problems.map((p) => (
          <div key={p} className="ms-8 mt-1 text-sm text-danger">{p}</div>
        ))}
      </li>
    )
  }

  return (
    <>
      <h1 className="mb-1 text-2xl font-bold">Senaryolar</h1>
      <p className="text-muted">
        Testleri sırayla, birbirine bağlı adımlar olarak çalıştırın: bir adımda çekilen değişken sonraki adımlarda{' '}
        <code>{'{{steps.adimAnahtari.ad}}'}</code> (ya da kısaca <code>{'{{ad}}'}</code>) ile kullanılır, bir adım kalınca
        senaryo durur. Adımlar farklı API'lerden olabilir. Testlerin arasına bekleme ve formülle değişken hesaplama
        adımları eklenebilir; koşullu adım (<GitBranch size={12} className="inline" aria-hidden />) yalnızca koşulu
        doğruysa çalışır. GET adımı (<RefreshCw size={12} className="inline" aria-hidden />) bir koşul sağlanana kadar
        tekrarlanabilir: asenkron bir işlemin bitmesini beklemek için. Temizlik bölümündeki adımlar
        (<Eraser size={12} className="inline" aria-hidden />) senaryo nasıl biterse bitsin en sonda çalışır.
      </p>

      {(error ?? workspace.error) && (
        <div className="alert alert-subtle-danger mt-4" role="alert">{error ?? workspace.error}</div>
      )}

      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="card-title text-lg">Tüm senaryolar</h2>
            {!formOpen && hasTests && (
              <button className="btn btn-outline-primary btn-sm inline-flex items-center gap-1" onClick={openNew}>
                <Plus size={14} /> Yeni senaryo
              </button>
            )}
          </div>

          {formOpen && (
            <form onSubmit={handleSubmit} className="mb-6 rounded-md border border-subtle p-4">
              <div className="mb-4 grid gap-4 sm:grid-cols-2">
                <div className="form-field">
                  <label htmlFor="scenarioName" className="form-label">Senaryo adı</label>
                  <input
                    id="scenarioName"
                    className="form-control"
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    placeholder="Ödeme yaşam döngüsü"
                    maxLength={200}
                    required
                  />
                </div>
                <div className="form-field">
                  <label htmlFor="scenarioDescription" className="form-label">Açıklama</label>
                  <input
                    id="scenarioDescription"
                    className="form-control"
                    value={description}
                    onChange={(e) => setDescription(e.target.value)}
                    maxLength={2000}
                  />
                </div>
              </div>

              <span className="form-label">Adımlar (çalışma sırasıyla)</span>
              {mainCount === 0 ? (
                <p className="mb-3 text-sm text-muted">Henüz adım yok. Aşağıdan API ve test seçip ekleyin.</p>
              ) : (
                <ol className="mb-3 flex list-none flex-col gap-1 ps-0">
                  {steps.slice(0, mainCount).map((_, index) => renderStep(index))}
                </ol>
              )}

              <div className="mb-4 flex flex-wrap items-center gap-2">
                <TestPicker workspace={workspace} onAdd={(ids) => addSteps(ids, 'MAIN')} />
                <span className="text-sm text-muted">ya da</span>
                <button type="button" className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1" onClick={() => addDelay('MAIN')}>
                  <Timer size={14} /> Bekle
                </button>
                <button type="button" className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1" onClick={() => addSetVariable('MAIN')}>
                  <Variable size={14} /> Değişken ata
                </button>
              </div>
              {steps.length > 0 && !hasRequestStep && (
                <p className="mb-4 text-sm text-danger">
                  Senaryoda en az bir test (istek) adımı olmalı{mainCount < steps.length && ' (temizlik adımları sayılmaz)'}.
                </p>
              )}

              {/* Temizlik: Java'daki finally bloğu gibi. Ana adımlardan ayrı bir kutu, ne zaman çalıştığı açık olsun. */}
              <section className="mb-4 rounded-md border border-dashed border-subtle p-3" aria-labelledby="cleanupTitle">
                <h3 id="cleanupTitle" className="mb-1 inline-flex items-center gap-1 text-sm font-semibold">
                  <Eraser size={14} aria-hidden /> Temizlik (her durumda çalışır)
                </h3>
                <p className="mb-2 text-sm text-muted">
                  Ana adımlar nasıl biterse bitsin (geçti, kaldı, belirsiz, süre doldu) en sonda çalışır; ör. senaryonun
                  oluşturduğu test kaydını siler. Kullandığı önceki adım çıktısı yoksa (o adım hiç çalışmadıysa) atlanır.
                  Temizlik adımı kalırsa senaryonun sonucu değişmez, uyarı verilir.
                </p>
                {mainCount < steps.length && (
                  <ol className="mb-3 flex list-none flex-col gap-1 ps-0">
                    {steps.slice(mainCount).map((_, k) => renderStep(mainCount + k))}
                  </ol>
                )}
                <div className="flex flex-wrap items-center gap-2">
                  <TestPicker workspace={workspace} onAdd={(ids) => addSteps(ids, 'CLEANUP')} />
                  <span className="text-sm text-muted">ya da</span>
                  <button type="button" className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1" onClick={() => addDelay('CLEANUP')}>
                    <Timer size={14} /> Bekle
                  </button>
                  <button type="button" className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1" onClick={() => addSetVariable('CLEANUP')}>
                    <Variable size={14} /> Değişken ata
                  </button>
                </div>
              </section>

              <DefaultVariablesEditor rows={defaults} onChange={setDefaults} inputVariables={formInputs} />
              {formMissing.length > 0 && (
                <p className="mb-4 text-sm text-danger">
                  Bu değişkenlere değer girin: {formMissing.join(', ')}. Senaryo çalıştırılırken değişken sorulmaz,
                  bu değerler kullanılır.
                </p>
              )}

              <div className="form-field mb-4">
                <label htmlFor="scenarioDataset" className="form-label">Veri seti (isteğe bağlı)</label>
                <select
                  id="scenarioDataset"
                  className="form-select sm:w-1/2"
                  value={datasetId ?? ''}
                  // <select>'in değeri hep metindir: "" → veri seti yok, diğerleri sayıya çevrilir.
                  onChange={(e) => setDatasetId(e.target.value === '' ? null : Number(e.target.value))}
                >
                  <option value="">Veri seti yok (bir kez çalışır)</option>
                  {datasets.map((d) => (
                    <option key={d.id} value={d.id}>
                      {d.name} · {d.rowCount} satır
                    </option>
                  ))}
                </select>
                <p className="mt-1 mb-0 text-sm text-muted">
                  {formDataset
                    ? `Senaryo her satır için bir kez çalışır (${formDataset.rowCount} iterasyon). Sütunlar: ${formDataset.columns.map((c) => `{{data.${c}}}`).join(', ')}`
                    : 'Seçilirse senaryo veri setinin her satırıyla ayrı ayrı çalışır; adımlar değerleri {{data.sutunAdi}} ile kullanır.'}
                </p>
                {formDataColumns.length > 0 && (
                  <p className="mt-1 mb-0 text-sm text-muted">
                    Adımların kullandığı sütunlar: {formDataColumns.join(', ')}
                  </p>
                )}
                {datasetProblem && <p className="mt-1 mb-0 text-sm text-danger">{datasetProblem}</p>}
              </div>

              <div className="flex gap-2">
                <button type="submit" className="btn btn-primary"
                  disabled={saving || !hasRequestStep || formMissing.length > 0 || datasetProblem !== null || hasStepProblems}>
                  {saving ? 'Kaydediliyor…' : editingId === null ? 'Senaryoyu kaydet' : 'Kaydet'}
                </button>
                <button type="button" className="btn btn-outline-neutral" onClick={closeForm}>Vazgeç</button>
              </div>
            </form>
          )}

          {scenarios.length === 0 ? (
            !formOpen && (
              <p className="mb-0 text-muted">
                {workspace.loading
                  ? 'Yükleniyor…'
                  : !hasTests
                    ? "Senaryo oluşturmak için önce bir API'de test kaydedin."
                    : 'Henüz senaryo yok. Testleri sıraya dizmek için "Yeni senaryo"ya basın.'}
              </p>
            )
          ) : (
            <div className="overflow-x-auto">
              <table className="table">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Ad</th>
                    <th scope="col">Adımlar</th>
                    <th scope="col">Son sonuç</th>
                    <th scope="col">Ortam</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {scenarios.map((scenario) => {
                    const last = lastResults[scenario.id]
                    const missing = missingDefaults(scenario)
                    // Çalıştırmayı engelleyen neden; yoksa null. Düğmenin üzerine gelince görünür.
                    const blocked =
                      resolveEnvironments(scenario.projects, workspace, environments[scenario.id] ?? {}) === null
                        ? "Ortamı olmayan API var. Önce o API'ye bir ortam ekleyin."
                        : missing.length > 0
                          ? `Varsayılanı olmayan değişken: ${missing.join(', ')}. Düzenle'den girin.`
                          : scenario.dataset?.rowCount === 0
                            ? `'${scenario.dataset.name}' veri seti boş. Veri setleri sayfasından satır ekleyin.`
                            : null
                    const counts = last ? runCounts(last) : null
                    return (
                      <tr key={scenario.id} className={scenario.id === shownResultId ? 'table-active' : undefined}>
                        <td className="ps-0">
                          <div className="font-semibold">{scenario.name}</div>
                          {scenario.description && <div className="text-sm text-muted">{scenario.description}</div>}
                          {/* Hangi projelerin (mikroservislerin) testlerini içerdiği. */}
                          <div className="mt-1 flex flex-wrap gap-1">
                            {scenario.projects.map((p) => <StepProject key={p.id} name={p.name} />)}
                          </div>
                          {scenario.dataset && (
                            <div className="mt-1 text-sm text-muted">
                              Veri seti: {scenario.dataset.name} · {scenario.dataset.rowCount} iterasyon
                            </div>
                          )}
                        </td>
                        <td className="text-sm text-muted">
                          {scenario.steps.filter((s) => s.phase !== 'CLEANUP').map((s) => s.displayName).join(' → ')}
                          {scenario.steps.some((s) => s.phase === 'CLEANUP') && (
                            <div className="mt-1 inline-flex items-center gap-1 text-xs">
                              <Eraser size={12} aria-hidden /> Temizlik:{' '}
                              {scenario.steps.filter((s) => s.phase === 'CLEANUP').map((s) => s.displayName).join(', ')}
                            </div>
                          )}
                        </td>
                        <td className="whitespace-nowrap">
                          {last && counts ? (
                            <button
                              type="button"
                              className={`badge ${last.passed ? 'badge-subtle-success' : 'badge-subtle-danger'}`}
                              onClick={() => setShownResultId(scenario.id)}
                              title="Sonucu göster"
                            >
                              {last.passed ? 'GEÇTİ' : 'KALDI'} · {counts.passed}/{counts.total}
                              {last.iterations && ' iterasyon'}
                            </button>
                          ) : (
                            <span className="text-muted">—</span>
                          )}
                          {last?.cleanupWarning && (
                            <span className="ms-1 text-warning" title={last.cleanupWarning}>
                              <TriangleAlert size={14} className="inline" aria-label="Temizlik tamamlanamadı" />
                            </span>
                          )}
                        </td>
                        <td>
                          <RowEnvironmentSelect
                            projects={scenario.projects}
                            workspace={workspace}
                            value={environments[scenario.id] ?? {}}
                            onChange={(next) => setEnvironments((prev) => ({ ...prev, [scenario.id]: next }))}
                          />
                        </td>
                        <td className="pe-0 text-end whitespace-nowrap">
                          {background.live && runningId === scenario.id ? (
                            <RunningControls text={progressText(background.live)}
                              cancelRequested={background.live.cancelRequested} onCancel={() => void handleCancel()} />
                          ) : (
                            <button
                              className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
                              onClick={() => void handleRun(scenario)}
                              disabled={runningId !== null || blocked !== null}
                              title={blocked ?? 'Seçili ortamda varsayılan değişkenlerle çalıştırır'}
                            >
                              <Play size={14} /> Çalıştır
                            </button>
                          )}
                          <button className="btn btn-text-primary btn-sm" onClick={() => startEdit(scenario)}>
                            Düzenle
                          </button>
                          <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(scenario)}>
                            Sil
                          </button>
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}

          {/* key: başka senaryonun sonucuna geçince açık adım bilgisi sıfırlansın. */}
          {shownResult && (
            <ScenarioRunResult key={`${shownResult.scenarioId}-${shownResult.startedAt}`} result={shownResult} />
          )}
        </div>
      </div>
    </>
  )
}
