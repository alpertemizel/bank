import { ArrowLeft, MousePointerClick } from 'lucide-react'
import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { errorMessage } from '../api/client'
import { listDatasets, type DatasetSummary } from '../api/datasets'
import type { NameValue } from '../api/explorer'
import { createScenario, getScenario, runsTest, updateScenario, type StepPhase } from '../api/scenarios'
import type { TestCase } from '../api/testCases'
import DefaultVariablesEditor from '../components/DefaultVariablesEditor'
import FlowCanvas from '../components/designer/FlowCanvas'
import {
  conditionExamples,
  fromScenario,
  insertAt,
  moveStep,
  newStep,
  stepProblems,
  toFlowSteps,
  toRequest,
  variablesForStep,
  type DesignStep,
  type DragItem,
} from '../components/designer/model'
import StepPalette from '../components/designer/StepPalette'
import StepPanel from '../components/designer/StepPanel'
import {
  keyFromName,
  NAME_PATTERN,
  scenarioDataColumns,
  scenarioInputs,
  syncRequiredRows,
  toRecord,
  toRows,
  uniqueKey,
  variablesBefore,
} from '../components/runVariables'
import { useWorkspace } from '../components/useWorkspace'
import { useSession } from '../session/useSession'

// "/scenarios/yeni" ve "/scenarios/:id": senaryo tasarımcısı (Faz 7). Üç bölüm:
//   solda palet      API'lerin testleri, bekleme ve değişken atama; akışa sürüklenir
//   ortada akış      adımlar çalışma sırasıyla; kutular sürüklenerek yer değiştirir
//   sağda panel      seçili adımın girdileri, çıktıları, doğrulamaları, koşulu
// Senaryonun adı, veri seti ve varsayılan değişkenleri üstte. Kaydedince senaryolar listesine dönülür.
export default function ScenarioDesignerPage() {
  const { scenarioId } = useParams()
  // key: adres /scenarios/30'dan /scenarios/yeni'ye değişince React aynı bileşeni yeniden kullanır ve eski
  // senaryonun adımları ekranda kalırdı. Farklı key = bileşen sıfırdan kurulur, durum (state) temiz başlar.
  return <Designer key={scenarioId} scenarioId={scenarioId} />
}

function Designer({ scenarioId }: { scenarioId: string | undefined }) {
  const isNew = scenarioId === 'yeni'
  const navigate = useNavigate()
  const workspace = useWorkspace()
  const { canAll, canAny } = useSession()
  // Kayıtlı senaryonun API'leri; hepsinde düzenleme yetkisi yoksa ekran yalnızca görüntülemek içindir.
  const [savedProjectIds, setSavedProjectIds] = useState<number[]>([])
  const canEdit = isNew ? canAny('EDIT') : canAll('EDIT', savedProjectIds)

  const [datasets, setDatasets] = useState<DatasetSummary[]>([])
  const [loading, setLoading] = useState(!isNew)
  const [error, setError] = useState<string | null>(null)
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [steps, setSteps] = useState<DesignStep[]>([])
  const [defaults, setDefaults] = useState<NameValue[]>([])
  const [datasetId, setDatasetId] = useState<number | null>(null)
  const [selectedUid, setSelectedUid] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  // Dar ekranda panel akışın altında; adım seçilince ona kaydırmak için panelin DOM düğümü.
  const panelRef = useRef<HTMLElement>(null)

  useEffect(() => {
    // matchMedia: CSS medya sorgusunu JS'ten sorar. 1280 px altı = panel üç sütuna sığmadı, akışın altında.
    if (selectedUid !== null && window.matchMedia('(max-width: 1279px)').matches) {
      panelRef.current?.scrollIntoView({ behavior: 'smooth', block: 'nearest' })
    }
  }, [selectedUid])

  useEffect(() => {
    listDatasets().then(setDatasets).catch((e) => setError(errorMessage(e)))
    if (isNew) return
    const id = Number(scenarioId)
    if (!Number.isInteger(id)) {
      setError('Senaryo bulunamadı.')
      setLoading(false)
      return
    }
    getScenario(id)
      .then((s) => {
        setName(s.name)
        setSavedProjectIds(s.projects.map((p) => p.id))
        setDescription(s.description ?? '')
        setSteps(fromScenario(s))
        setDefaults(toRows(s.defaultVariables))
        setDatasetId(s.dataset?.id ?? null)
      })
      .catch((e) => setError(errorMessage(e)))
      .finally(() => setLoading(false))
  }, [isNew, scenarioId])

  // Testi id'sinden bulmak için tüm projelerin testleri tek haritada. useMemo: yalnızca testler değişince kurulur.
  const testCaseById = useMemo(
    () => new Map<number, TestCase>(Object.values(workspace.testsByProject).flat().map((tc) => [tc.id, tc])),
    [workspace.testsByProject],
  )
  const projectNameById = new Map(workspace.projects.map((p) => [p.id, p.name]))

  // Değişken hesapları (canlı, kaydetmeden): istenen değişkenler, sütunlar, adım sorunları.
  const flowSteps = toFlowSteps(steps, testCaseById)
  const formInputs = scenarioInputs(flowSteps)
  const problems = stepProblems(steps, flowSteps, testCaseById)
  const hasStepProblems = problems.some((p) => p.length > 0)
  const hasRequestStep = steps.some((s) => s.phase === 'MAIN' && runsTest(s.type))
  const givenDefaults = toRecord(defaults)
  const formMissing = formInputs.filter((n) => givenDefaults[n] === undefined)
  const dataColumns = scenarioDataColumns(flowSteps)
  const dataset = datasets.find((d) => d.id === datasetId) ?? null
  const missingColumns = dataset ? dataColumns.filter((c) => !dataset.columns.includes(c)) : []
  const datasetProblem =
    dataColumns.length > 0 && dataset === null
      ? 'Adımlar veri seti değişkeni kullanıyor; bir veri seti seçin.'
      : missingColumns.length > 0 ? `Seçili veri setinde şu sütunlar yok: ${missingColumns.join(', ')}.` : null
  const defaultNames = defaults.map((r) => r.name.trim()).filter((n) => NAME_PATTERN.test(n))

  // Kaydetmeyi engelleyenler; düğmenin altında yazılır.
  const blockers = [
    ...(name.trim() === '' ? ['senaryoya bir ad verin'] : []),
    ...(!hasRequestStep ? ['en az bir test (istek) adımı ekleyin'] : []),
    ...(hasStepProblems ? ['adımlardaki sorunları düzeltin (kırmızı kutular)'] : []),
    ...(formMissing.length > 0 ? [`şu değişkenlere varsayılan değer girin: ${formMissing.join(', ')}`] : []),
    ...(datasetProblem ? [datasetProblem.charAt(0).toLocaleLowerCase('tr') + datasetProblem.slice(1, -1)] : []),
  ]

  // Adım eklendikçe istenen değişkenler için boş satır açılır; artık istenmeyen boş satır kalkar.
  const formInputsKey = formInputs.join(',')
  useEffect(() => {
    setDefaults((rows) => syncRequiredRows(rows, formInputs))
    // formInputs her çizimde yeni dizi; içeriği değişince çalışsın diye metin anahtarına bağlı.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [formInputsKey])

  // Paletten gelen öğeden yeni adım. Testin anahtarı adından önerilir ("Token al" → "tokenAl").
  function stepFor(item: DragItem): DesignStep | null {
    const taken = steps.map((s) => s.key)
    if (item.kind === 'test') {
      const base = keyFromName(testCaseById.get(item.testCaseId)?.name ?? 'step')
      return newStep('REQUEST', uniqueKey(base, taken), { testCaseId: item.testCaseId })
    }
    if (item.kind === 'DELAY') return newStep('DELAY', uniqueKey('bekle', taken), { delayMs: '2000' })
    if (item.kind === 'SET_VARIABLE') {
      return newStep('SET_VARIABLE', uniqueKey('hesapla', taken), { assignments: [{ name: '', formula: '' }] })
    }
    return null
  }

  function handleDrop(item: DragItem, phase: StepPhase, position: number) {
    if (item.kind === 'move') {
      setSteps(moveStep(steps, item.uid, phase, position))
      setSelectedUid(item.uid)
      return
    }
    const added = stepFor(item)
    if (!added) return
    setSteps(insertAt(steps, [added], phase, position))
    setSelectedUid(added.uid)
  }

  // Paletteki "+" düğmesi: ana akışın sonuna.
  function handleAdd(item: DragItem) {
    handleDrop(item, 'MAIN', Number.MAX_SAFE_INTEGER)
  }

  function updateStep(uid: string, changes: Partial<DesignStep>) {
    const current = steps.find((s) => s.uid === uid)
    if (!current) return
    // Bölüm değişince adım yeni bölümün sonuna taşınır (liste hep "önce ana adımlar, sonra temizlik").
    const moved = changes.phase && changes.phase !== current.phase
      ? moveStep(steps, uid, changes.phase, Number.MAX_SAFE_INTEGER)
      : steps
    setSteps(moved.map((s) => (s.uid === uid ? { ...s, ...changes } : s)))
  }

  // Bölümü içindeki sırası (0'dan) ve bölümdeki adım sayısı.
  function sectionPosition(step: DesignStep): { position: number; size: number } {
    const section = steps.filter((s) => s.phase === step.phase)
    return { position: section.findIndex((s) => s.uid === step.uid), size: section.length }
  }

  function moveWithin(step: DesignStep, direction: -1 | 1) {
    const { position } = sectionPosition(step)
    setSteps(moveStep(steps, step.uid, step.phase, position + direction))
  }

  function removeStep(uid: string) {
    setSteps(steps.filter((s) => s.uid !== uid))
    setSelectedUid(null)
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      const body = {
        name,
        description: description.trim() === '' ? null : description,
        steps: steps.map(toRequest),
        defaultVariables: toRecord(defaults),
        datasetId,
      }
      if (isNew) await createScenario(body)
      else await updateScenario(Number(scenarioId), body)
      navigate('/scenarios')
    } catch (e) {
      setError(errorMessage(e))
      window.scrollTo({ top: 0, behavior: 'smooth' })
    } finally {
      setSaving(false)
    }
  }

  const selectedIndex = steps.findIndex((s) => s.uid === selectedUid)
  const selected = selectedIndex >= 0 ? steps[selectedIndex] : null

  if (loading) return <p className="text-muted">Yükleniyor…</p>

  return (
    <form onSubmit={handleSubmit}>
      <Link to="/scenarios" className="link mb-2 inline-flex items-center gap-1 text-sm text-muted">
        <ArrowLeft size={14} aria-hidden /> Senaryolar
      </Link>
      <div className="mb-4 flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="mb-1 text-2xl font-bold">{isNew ? 'Yeni senaryo' : name || 'Senaryo'}</h1>
          <p className="mb-0 text-muted">
            Testleri soldan akışa sürükleyin; bir adıma tıklayınca girdilerini, çıktılarını ve koşulunu sağda ayarlayın.
          </p>
        </div>
        <div className="flex flex-col items-end gap-1">
          <div className="flex gap-2">
            <Link to="/scenarios" className="btn btn-outline-neutral">Vazgeç</Link>
            {canEdit ? (
              <button type="submit" className="btn btn-primary" disabled={saving || blockers.length > 0}>
                {saving ? 'Kaydediliyor…' : 'Kaydet'}
              </button>
            ) : (
              <span className="badge badge-subtle-neutral self-center">Yalnızca görüntüleme</span>
            )}
          </div>
          {canEdit && blockers.length > 0 && steps.length > 0 && (
            <p className="mb-0 max-w-md text-end text-xs text-danger">Kaydetmek için: {blockers.join('; ')}.</p>
          )}
        </div>
      </div>

      {(error ?? workspace.error) && (
        <div className="alert alert-subtle-danger mb-4" role="alert">{error ?? workspace.error}</div>
      )}

      <div className="card mb-4 border-0">
        <div className="card-body grid gap-4 p-5 lg:grid-cols-2">
          <div className="form-field">
            <label htmlFor="scenarioName" className="form-label">Senaryo adı</label>
            <input id="scenarioName" className="form-control" value={name} onChange={(e) => setName(e.target.value)}
              placeholder="Para transferi" maxLength={200} required />
          </div>
          <div className="form-field">
            <label htmlFor="scenarioDescription" className="form-label">Açıklama</label>
            <input id="scenarioDescription" className="form-control" value={description}
              onChange={(e) => setDescription(e.target.value)} maxLength={2000} />
          </div>
          <div className="form-field">
            <label htmlFor="scenarioDataset" className="form-label">Veri seti (isteğe bağlı)</label>
            <select id="scenarioDataset" className="form-select" value={datasetId ?? ''}
              onChange={(e) => setDatasetId(e.target.value === '' ? null : Number(e.target.value))}>
              <option value="">Veri seti yok (bir kez çalışır)</option>
              {datasets.map((d) => <option key={d.id} value={d.id}>{d.name} · {d.rowCount} satır</option>)}
            </select>
            <p className="mt-1 mb-0 text-sm text-muted">
              {dataset
                ? `Her satır için bir kez çalışır (${dataset.rowCount} iterasyon). Sütunlar girdi olarak seçilebilir: ${dataset.columns.join(', ')}.`
                : 'Seçilirse senaryo veri setinin her satırıyla ayrı ayrı çalışır.'}
            </p>
            {datasetProblem && <p className="mt-1 mb-0 text-sm text-danger">{datasetProblem}</p>}
          </div>
          <div>
            <DefaultVariablesEditor rows={defaults} onChange={setDefaults} inputVariables={formInputs} />
          </div>
        </div>
      </div>

      {/* Geniş ekranda üç sütun (palet | akış | panel); 1024-1280 px arası panel akışın altına iner. */}
      <div className="grid items-start gap-4 lg:grid-cols-[13rem_minmax(0,1fr)] xl:grid-cols-[14rem_minmax(0,1fr)_21rem]">
        <aside className="card border-0 xl:sticky xl:top-4" aria-label="Eklenebilecek adımlar">
          <div className="card-body overflow-y-auto p-4 xl:max-h-[calc(100vh-2rem)]">
            <StepPalette workspace={workspace} onAdd={handleAdd} />
          </div>
        </aside>

        <section className="card border-0" aria-label="Senaryo akışı">
          <div className="card-body p-5">
            <FlowCanvas steps={steps} flowSteps={flowSteps} testCaseById={testCaseById} projectNameById={projectNameById}
              problems={problems} selectedUid={selectedUid} onSelect={setSelectedUid} onDrop={handleDrop}
              datasetLabel={dataset ? `${dataset.name}, her satır için` : null} />
          </div>
        </section>

        <aside ref={panelRef} className="card scroll-mt-4 border-0 lg:col-span-2 xl:sticky xl:top-4 xl:col-span-1" aria-label="Adım ayarları">
          <div className="card-body overflow-y-auto p-4 xl:max-h-[calc(100vh-2rem)]">
            {selected ? (
              <StepPanel
                key={selected.uid}
                step={selected}
                index={selectedIndex}
                flowStep={flowSteps[selectedIndex]}
                testCase={selected.testCaseId === null ? undefined : testCaseById.get(selected.testCaseId)}
                problems={problems[selectedIndex]}
                variables={variablesForStep(flowSteps, selectedIndex, dataset?.columns ?? dataColumns, defaultNames, dataset !== null)}
                knownBefore={new Set(variablesBefore(flowSteps, selectedIndex).filter((v) => !v.includes('.')))}
                defaults={new Set(Object.keys(givenDefaults))}
                conditionExamples={conditionExamples(dataset?.columns[0] ?? dataColumns[0],
                  steps.slice(0, selectedIndex).reverse().find((s) => runsTest(s.type))?.key)}
                canMoveUp={sectionPosition(selected).position > 0}
                canMoveDown={sectionPosition(selected).position < sectionPosition(selected).size - 1}
                onChange={(changes) => updateStep(selected.uid, changes)}
                onMove={(direction) => moveWithin(selected, direction)}
                onRemove={() => removeStep(selected.uid)}
                onClose={() => setSelectedUid(null)}
              />
            ) : (
              <div className="text-sm text-muted">
                <MousePointerClick size={20} className="mb-2" aria-hidden />
                <p>Ayarlarını görmek için akıştan bir adım seçin.</p>
                {formInputs.length > 0 && (
                  <p className="mb-2">
                    Senaryonun dışarıdan istediği değişkenler: <code>{formInputs.join(', ')}</code>. Değerlerini
                    üstte "Varsayılan değişkenler"e girin ya da adımın Girdiler sekmesinden bir kaynağa bağlayın.
                  </p>
                )}
                {dataColumns.length > 0 && <p className="mb-0">Kullanılan veri seti sütunları: {dataColumns.join(', ')}</p>}
              </div>
            )}
          </div>
        </aside>
      </div>
    </form>
  )
}
