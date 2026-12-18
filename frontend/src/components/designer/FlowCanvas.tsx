import { ArrowDown, Database, Eraser, GitBranch, GripVertical, Link2, Play, RefreshCw, Timer, TriangleAlert, Variable } from 'lucide-react'
import { useState, type DragEvent, type KeyboardEvent } from 'react'
import type { StepPhase } from '../../api/scenarios'
import type { TestCase } from '../../api/testCases'
import { methodBadgeClass } from '../methodBadge'
import { stepOutputs, type FlowStep } from '../runVariables'
import StepProject from '../StepProject'
import { DRAG_TYPE, readDragItem, type DesignStep, type DragItem } from './model'

// Tasarımcının ortasındaki akış (tuval): adımlar yukarıdan aşağı, çalışma sırasıyla kutular ve oklar.
// Motor adımları sırayla çalıştırdığı için akış da dikey; koşullu adım dallanmaz, koşulu yanlışsa atlanır.
//
// Adımlar arasındaki her ok bir bırakma yeri: paletten sürüklenen test oraya eklenir, akıştaki bir kutu oraya
// taşınır. Ana akış ve temizlik iki ayrı bölüm; temizlik adımları ana adımlar nasıl biterse bitsin en sonda çalışır.
type Props = {
  steps: DesignStep[]
  flowSteps: FlowStep[]
  testCaseById: Map<number, TestCase>
  projectNameById: Map<number, string>
  problems: string[][]
  selectedUid: string | null
  datasetLabel: string | null
  onSelect: (uid: string) => void
  onDrop: (item: DragItem, phase: StepPhase, position: number) => void
}

export default function FlowCanvas(props: Props) {
  const { steps } = props
  const main = steps.map((s, i) => ({ step: s, index: i })).filter(({ step }) => step.phase === 'MAIN')
  const cleanup = steps.map((s, i) => ({ step: s, index: i })).filter(({ step }) => step.phase === 'CLEANUP')

  return (
    <div className="flex flex-col items-stretch">
      <div className="mx-auto inline-flex items-center gap-2 rounded-full border border-subtle bg-body px-3 py-1 text-sm">
        {props.datasetLabel ? <Database size={14} aria-hidden /> : <Play size={14} aria-hidden />}
        {props.datasetLabel ? `Başla · ${props.datasetLabel}` : 'Başla'}
      </div>
      <Section {...props} phase="MAIN" items={main}
        empty="Soldan bir testi buraya sürükleyin ya da + ile ekleyin." />

      <div className="mt-6 rounded-md border border-dashed border-subtle p-3">
        <h3 className="mb-1 inline-flex items-center gap-1 text-sm font-semibold">
          <Eraser size={14} aria-hidden /> Temizlik (her durumda çalışır)
        </h3>
        <p className="mb-0 text-xs text-muted">
          Ana adımlar nasıl biterse bitsin en sonda çalışır; ör. senaryonun oluşturduğu test kaydını siler.
        </p>
        <Section {...props} phase="CLEANUP" items={cleanup} empty="Temizlik adımını buraya sürükleyin (isteğe bağlı)." />
      </div>
    </div>
  )
}

function Section({ phase, items, empty, ...props }: Props & {
  phase: StepPhase
  items: { step: DesignStep; index: number }[]
  empty: string
}) {
  if (items.length === 0) {
    return <DropZone phase={phase} position={0} onDrop={props.onDrop} large label={empty} />
  }
  return (
    <ol className="mb-0 flex list-none flex-col ps-0">
      {items.map(({ step, index }, k) => (
        <li key={step.uid} className="flex flex-col">
          <DropZone phase={phase} position={k} onDrop={props.onDrop} />
          <StepNode {...props} step={step} index={index} />
        </li>
      ))}
      <li><DropZone phase={phase} position={items.length} onDrop={props.onDrop} last /></li>
    </ol>
  )
}

// Adımların arasındaki ok; üzerine bir şey sürüklenince "buraya bırak" diye vurgulanır.
function DropZone({ phase, position, onDrop, large, last, label }: {
  phase: StepPhase
  position: number
  onDrop: Props['onDrop']
  large?: boolean
  last?: boolean
  label?: string
}) {
  const [over, setOver] = useState(false)

  function handleOver(event: DragEvent) {
    // types: sürüklenen verinin türleri. Bizim adımımız değilse (ör. dosya) bırakmaya izin verme.
    if (!event.dataTransfer.types.includes(DRAG_TYPE)) return
    // preventDefault: "buraya bırakılabilir" demenin yolu; yapılmazsa tarayıcı drop olayını hiç göndermez.
    event.preventDefault()
    setOver(true)
  }

  function handleDrop(event: DragEvent) {
    event.preventDefault()
    setOver(false)
    const item = readDragItem(event)
    if (item) onDrop(item, phase, position)
  }

  if (large) {
    return (
      <div onDragOver={handleOver} onDragLeave={() => setOver(false)} onDrop={handleDrop}
        className={`mt-3 rounded-md border-2 border-dashed p-6 text-center text-sm ${over ? 'border-primary bg-primary-lighter text-primary' : 'border-subtle text-muted'}`}>
        {label}
      </div>
    )
  }
  return (
    <div onDragOver={handleOver} onDragLeave={() => setOver(false)} onDrop={handleDrop}
      className={`flex items-center justify-center transition-all ${over ? 'my-1 h-10 rounded-md border-2 border-dashed border-primary bg-primary-lighter' : last ? 'h-6' : 'h-7'}`}>
      {over ? <span className="text-xs text-primary">Buraya bırak</span>
        : !last && <ArrowDown size={16} className="text-muted" aria-hidden />}
    </div>
  )
}

function StepNode({ step, index, flowSteps, testCaseById, projectNameById, problems, selectedUid, onSelect }: Props & {
  step: DesignStep
  index: number
}) {
  const testCase = step.testCaseId === null ? undefined : testCaseById.get(step.testCaseId)
  const selected = step.uid === selectedUid
  const stepProblems = problems[index] ?? []
  const outputs = stepOutputs(flowSteps[index])
  const title = step.name.trim() || (testCase?.name ?? (step.type === 'DELAY' ? 'Bekle' : step.type === 'SET_VARIABLE' ? 'Değişken ata' : `Test #${step.testCaseId}`))

  function onDragStart(event: DragEvent) {
    event.dataTransfer.setData(DRAG_TYPE, JSON.stringify({ kind: 'move', uid: step.uid } satisfies DragItem))
    event.dataTransfer.effectAllowed = 'move'
  }

  function onKey(event: KeyboardEvent) {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault()
      onSelect(step.uid)
    }
  }

  return (
    // role="button": div tıklanabilir bir düğme gibi davranıyor; ekran okuyucu ve klavye (Tab + Enter) için.
    <div role="button" tabIndex={0} draggable onDragStart={onDragStart} onClick={() => onSelect(step.uid)} onKeyDown={onKey}
      aria-pressed={selected} aria-label={`${index + 1}. adım: ${title}`}
      className={`group cursor-pointer rounded-lg border bg-body p-3 shadow-xs transition-colors ${selected ? 'border-primary ring-2 ring-primary/30' : stepProblems.length > 0 ? 'border-danger' : 'border-subtle hover:border-primary'}`}>
      <div className="flex items-center gap-2">
        <GripVertical size={14} className="shrink-0 cursor-grab text-muted" aria-hidden />
        <span className="flex size-6 shrink-0 items-center justify-center rounded-full bg-subtle text-xs font-semibold">{index + 1}</span>
        <StepIcon type={step.type} />
        <span className="min-w-0 truncate font-semibold">{title}</span>
        {testCase && <StepProject name={projectNameById.get(testCase.projectId)} />}
        {stepProblems.length > 0 && (
          <span className="ms-auto inline-flex shrink-0 items-center gap-1 text-xs text-danger" title={stepProblems.join('\n')}>
            <TriangleAlert size={14} aria-hidden /> {stepProblems.length} sorun
          </span>
        )}
      </div>

      <div className="mt-1 ms-14 flex min-w-0 items-center gap-2 text-sm text-muted">
        {testCase && (
          <>
            <span className={`badge font-mono ${methodBadgeClass(testCase.method)}`}>{testCase.method}</span>
            <code className="truncate">{testCase.path}</code>
          </>
        )}
        {step.type === 'DELAY' && <span>{step.delayMs || '?'} ms bekler</span>}
        {step.type === 'SET_VARIABLE' && (
          <span className="truncate font-mono">
            {step.assignments.map((a) => a.name || '?').join(', ') || 'atama yok'}
          </span>
        )}
        <code className="ms-auto shrink-0 text-xs">{step.key}</code>
      </div>

      {(step.condition.trim() !== '' || step.type === 'POLL' || step.inputs.length > 0 || outputs.length > 0) && (
        <div className="mt-2 ms-14 flex flex-wrap gap-1 text-xs">
          {step.condition.trim() !== '' && (
            <span className="badge badge-subtle-warning inline-flex max-w-full items-center gap-1 font-normal" title={step.condition}>
              <GitBranch size={12} aria-hidden /> <span className="truncate">Koşullu: {step.condition}</span>
            </span>
          )}
          {step.type === 'POLL' && (
            <span className="badge badge-subtle-info inline-flex items-center gap-1 font-normal">
              <RefreshCw size={12} aria-hidden /> Koşul sağlanana kadar her {step.pollIntervalSec || '?'} sn
            </span>
          )}
          {step.inputs.length > 0 && (
            <span className="badge badge-subtle-neutral inline-flex items-center gap-1 font-normal"
              title={step.inputs.map((i) => `${i.name} ← ${i.value}`).join('\n')}>
              <Link2 size={12} aria-hidden /> {step.inputs.length} girdi bağlı
            </span>
          )}
          {outputs.length > 0 && (
            <span className="badge badge-subtle-success max-w-full truncate font-normal" title={outputs.map((o) => `{{steps.${step.key}.${o}}}`).join('\n')}>
              Çıktı: {outputs.join(', ')}
            </span>
          )}
        </div>
      )}
    </div>
  )
}

export function StepIcon({ type }: { type: DesignStep['type'] }) {
  const Icon = type === 'DELAY' ? Timer : type === 'SET_VARIABLE' ? Variable : type === 'POLL' ? RefreshCw : Play
  return <Icon size={14} className="shrink-0 text-primary" aria-hidden />
}
