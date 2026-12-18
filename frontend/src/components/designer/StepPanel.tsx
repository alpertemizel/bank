import { ArrowDown, ArrowUp, ExternalLink, Plus, Trash2, TriangleAlert, X } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { MAX_DELAY_MS, runsTest, type Assignment, type StepPhase } from '../../api/scenarios'
import { isSafeMethod, type TestCase } from '../../api/testCases'
import FormulaInput from '../FormulaInput'
import { methodBadgeClass } from '../methodBadge'
import { HTTP_STATUS, NAME_PATTERN, stepOutputs, testPlainVariables, type FlowStep } from '../runVariables'
import ConditionBuilder from './ConditionBuilder'
import { StepIcon } from './FlowCanvas'
import InputMappingEditor from './InputMappingEditor'
import { ASSIGNMENT_EXAMPLES, pollExamples, type DesignStep } from './model'

// Tasarımcının sağ paneli: seçili adımın ayarları. Mimari belgedeki "adıma tıkla, girdilerini, çıktılarını ve
// doğrulamalarını gör". Sekmeler adımın türüne göre:
//   test adımı    Girdiler · Çıktılar · Doğrulamalar · Akış (koşul, sorgula)
//   bekle         Akış
//   değişken ata  Atamalar · Akış
type Tab = 'inputs' | 'outputs' | 'assertions' | 'assign' | 'flow'

type Props = {
  step: DesignStep
  index: number
  flowStep: FlowStep
  testCase: TestCase | undefined
  problems: string[]
  // Bu adımda kullanılabilecek değişkenler ({{ }} olmadan)
  variables: string[]
  knownBefore: Set<string>
  defaults: Set<string>
  conditionExamples: string[]
  canMoveUp: boolean
  canMoveDown: boolean
  onChange: (changes: Partial<DesignStep>) => void
  onMove: (direction: -1 | 1) => void
  onRemove: () => void
  onClose: () => void
}

export default function StepPanel(props: Props) {
  const { step, index, testCase, problems } = props
  const isTest = runsTest(step.type)
  const tabs: { key: Tab; label: string }[] = isTest
    ? [
        { key: 'inputs', label: `Girdiler${step.inputs.length > 0 ? ` (${step.inputs.length})` : ''}` },
        { key: 'outputs', label: 'Çıktılar' },
        { key: 'assertions', label: 'Doğrulamalar' },
        { key: 'flow', label: 'Akış' },
      ]
    : step.type === 'SET_VARIABLE'
      ? [{ key: 'assign', label: 'Atamalar' }, { key: 'flow', label: 'Akış' }]
      : [{ key: 'flow', label: 'Akış' }]
  const [tab, setTab] = useState<Tab>(tabs[0].key)
  const current = tabs.some((t) => t.key === tab) ? tab : tabs[0].key
  const label = `${index + 1}. adım`

  return (
    <div className="flex flex-col gap-3">
      <div className="flex items-start gap-2">
        <StepIcon type={step.type} />
        <div className="min-w-0 flex-1">
          <div className="text-xs text-muted">{label}</div>
          <div className="truncate font-semibold">{step.name.trim() || testCase?.name || typeName(step)}</div>
          {testCase && (
            <div className="mt-0.5 flex min-w-0 items-center gap-1 text-xs">
              <span className={`badge font-mono ${methodBadgeClass(testCase.method)}`}>{testCase.method}</span>
              <code className="truncate text-muted">{testCase.path}</code>
            </div>
          )}
        </div>
        <button type="button" className="btn btn-icon btn-sm" onClick={() => props.onMove(-1)} disabled={!props.canMoveUp}
          aria-label="Yukarı taşı" title="Yukarı taşı"><ArrowUp size={14} /></button>
        <button type="button" className="btn btn-icon btn-sm" onClick={() => props.onMove(1)} disabled={!props.canMoveDown}
          aria-label="Aşağı taşı" title="Aşağı taşı"><ArrowDown size={14} /></button>
        <button type="button" className="btn btn-icon btn-sm text-danger" onClick={props.onRemove}
          aria-label="Adımı sil" title="Adımı sil"><Trash2 size={14} /></button>
        <button type="button" className="btn btn-icon btn-sm" onClick={props.onClose} aria-label="Paneli kapat"
          title="Paneli kapat"><X size={14} /></button>
      </div>

      <div className="grid grid-cols-2 gap-2">
        <div className="form-field">
          <label className="form-label text-xs" htmlFor="stepKey">Anahtar</label>
          <input id="stepKey" className={`form-control form-control-sm font-mono ${NAME_PATTERN.test(step.key) ? '' : 'is-invalid'}`}
            value={step.key} maxLength={64} onChange={(e) => props.onChange({ key: e.target.value.trim() })}
            title="Sonraki adımlar bu adımın çıktılarını {{steps.anahtar.ad}} ile kullanır" />
        </div>
        <div className="form-field">
          <label className="form-label text-xs" htmlFor="stepPhase">Bölüm</label>
          <select id="stepPhase" className="form-select form-select-sm" value={step.phase}
            onChange={(e) => props.onChange({ phase: e.target.value as StepPhase })}>
            <option value="MAIN">Ana akış</option>
            <option value="CLEANUP">Temizlik</option>
          </select>
        </div>
        <div className="form-field col-span-2">
          <label className="form-label text-xs" htmlFor="stepName">Görünen ad (isteğe bağlı)</label>
          <input id="stepName" className="form-control form-control-sm" value={step.name} maxLength={200}
            onChange={(e) => props.onChange({ name: e.target.value })} placeholder={testCase?.name ?? typeName(step)} />
        </div>
        {step.type === 'DELAY' && (
          <div className="form-field col-span-2">
            <label className="form-label text-xs" htmlFor="stepDelay">Bekleme (ms, en fazla 60 sn)</label>
            <input id="stepDelay" type="number" className="form-control form-control-sm" value={step.delayMs} min={1}
              max={MAX_DELAY_MS} onChange={(e) => props.onChange({ delayMs: e.target.value })} />
          </div>
        )}
      </div>

      <div className="nav nav-underline border-b border-subtle" role="tablist" aria-label="Adım ayarları">
        {tabs.map((t) => (
          <button key={t.key} type="button" role="tab" aria-selected={current === t.key}
            className={`nav-link px-2 py-1.5 text-sm ${current === t.key ? 'active font-semibold' : 'text-muted'}`}
            onClick={() => setTab(t.key)}>
            {t.label}
          </button>
        ))}
      </div>

      <div role="tabpanel">
        {current === 'inputs' && testCase && (
          <>
            <p className="mb-3 text-xs text-muted">
              Testin değişkenlerine bu adımda nereden değer verileceği. Yalnızca bu adımda geçerlidir; testin kendisi
              değişmez.
            </p>
            <InputMappingEditor testVariables={testPlainVariables(testCase)} inputs={step.inputs}
              onChange={(inputs) => props.onChange({ inputs })} variables={props.variables}
              knownBefore={props.knownBefore} defaults={props.defaults} />
          </>
        )}
        {current === 'outputs' && <Outputs step={step} flowStep={props.flowStep} testCase={testCase} />}
        {current === 'assertions' && testCase && <Assertions testCase={testCase} />}
        {current === 'assign' && <Assignments {...props} label={label} />}
        {current === 'flow' && <Flow {...props} label={label} />}
      </div>

      {problems.length > 0 && (
        <div className="alert alert-subtle-danger mb-0 text-sm" role="alert">
          <div className="mb-1 inline-flex items-center gap-1 font-semibold"><TriangleAlert size={14} aria-hidden /> Sorunlar</div>
          <ul className="mb-0 ps-4">
            {problems.map((p) => <li key={p}>{p}</li>)}
          </ul>
        </div>
      )}
    </div>
  )
}

function typeName(step: DesignStep): string {
  return step.type === 'DELAY' ? 'Bekle' : step.type === 'SET_VARIABLE' ? 'Değişken ata' : 'Test'
}

// Adımın sonraki adımlara verdikleri: her biri {{steps.anahtar.ad}} ile kullanılır.
function Outputs({ step, flowStep, testCase }: { step: DesignStep; flowStep: FlowStep; testCase: TestCase | undefined }) {
  const outputs = stepOutputs(flowStep)
  if (outputs.length === 0) return <p className="mb-0 text-sm text-muted">Bu adımın çıktısı yok.</p>
  const source = (name: string) => {
    if (name === HTTP_STATUS) return 'yanıtın HTTP durum kodu (her test adımında)'
    const e = testCase?.extractions.find((x) => x.variable === name)
    return e ? `${e.source === 'HEADER' ? 'başlık' : 'yanıt'}: ${e.expression}${e.optional ? ' (isteğe bağlı)' : ''}` : 'atanan değer'
  }
  return (
    <>
      <p className="mb-2 text-xs text-muted">Sonraki adımlar bu değerleri girdi olarak seçebilir.</p>
      <ul className="mb-0 flex list-none flex-col gap-1.5 ps-0">
        {outputs.map((o) => (
          <li key={o} className="rounded-md bg-subtle px-2 py-1">
            <code className="text-sm">{`{{steps.${step.key}.${o}}}`}</code>
            <div className="text-xs text-muted">{source(o)}</div>
          </li>
        ))}
      </ul>
    </>
  )
}

// Testin doğrulamaları (salt okunur): testin kendisinde düzenlenir, senaryodaki her kullanımda aynıdır.
function Assertions({ testCase }: { testCase: TestCase }) {
  return (
    <>
      {testCase.assertions.length === 0 ? (
        <p className="mb-2 text-sm text-muted">Bu testte doğrulama yok.</p>
      ) : (
        <ul className="mb-2 flex list-none flex-col gap-1.5 ps-0">
          {testCase.assertions.map((a, i) => (
            <li key={i} className="rounded-md bg-subtle px-2 py-1 text-sm">
              <span className="font-semibold">{a.type}</span>
              {a.target && <code className="ms-1">{a.target}</code>}
              <span className="ms-1 text-muted">{a.operator}</span>
              {a.expected !== null && <code className="ms-1">{a.expected}</code>}
              {a.formula && <span className="badge badge-subtle-info ms-1">ƒx</span>}
            </li>
          ))}
        </ul>
      )}
      <Link to={`/projects/${testCase.projectId}/testler`} className="link link-primary inline-flex items-center gap-1 text-sm">
        Testi API sayfasında düzenle <ExternalLink size={12} aria-hidden />
      </Link>
    </>
  )
}

function Assignments({ step, variables, onChange, label }: Props & { label: string }) {
  function update(k: number, changes: Partial<Assignment>) {
    onChange({ assignments: step.assignments.map((a, j) => (j === k ? { ...a, ...changes } : a)) })
  }
  return (
    <div className="flex flex-col gap-2">
      {step.assignments.map((a, k) => (
        <div key={k} className="rounded-md bg-subtle p-2">
          <div className="mb-1 flex items-center gap-1">
            <input className="form-control form-control-sm min-w-0 flex-1 font-mono" value={a.name} maxLength={64}
              onChange={(e) => update(k, { name: e.target.value.trim() })} placeholder="beklenenBakiye"
              aria-label={`${label}: ${k + 1}. değişkenin adı`} />
            <span className="font-mono text-muted">=</span>
            <button type="button" className="btn btn-icon btn-sm" aria-label={`${k + 1}. atamayı sil`}
              onClick={() => onChange({ assignments: step.assignments.filter((_, j) => j !== k) })}>
              <X size={14} />
            </button>
          </div>
          <FormulaInput className="w-full" value={a.formula} onChange={(formula) => update(k, { formula })}
            // Aynı adımda önceki atamaların sonucu da {{ad}} ile kullanılabilir.
            variables={[...new Set([...variables,
              ...step.assignments.slice(0, k).map((x) => x.name.trim()).filter((n) => NAME_PATTERN.test(n))])]}
            examples={ASSIGNMENT_EXAMPLES} placeholder="{{steps.once.bakiye}} - {{data.tutar}}"
            ariaLabel={`${label}: ${k + 1}. değişkenin formülü`} />
        </div>
      ))}
      <div>
        <button type="button" className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
          onClick={() => onChange({ assignments: [...step.assignments, { name: '', formula: '' }] })}
          disabled={step.assignments.length >= 20}>
          <Plus size={14} /> Atama ekle
        </button>
      </div>
    </div>
  )
}

// Adımın akıştaki davranışı: koşul (yanlışsa atlanır) ve test adımında "koşul sağlanana kadar tekrarla".
function Flow({ step, testCase, variables, conditionExamples, onChange, flowStep, label }: Props & { label: string }) {
  const canPoll = testCase === undefined || isSafeMethod(testCase.method)
  return (
    <div className="flex flex-col gap-4">
      <div>
        <h4 className="mb-1 text-sm font-semibold">Koşul</h4>
        <p className="mb-2 text-xs text-muted">Yalnızca koşul doğruysa çalışır; yanlışsa adım atlanır, senaryo sürer. Boşsa her zaman çalışır.</p>
        <ConditionBuilder key={step.uid} value={step.condition} onChange={(condition) => onChange({ condition })}
          variables={variables} examples={conditionExamples} ariaLabel={`${label}: koşul`} />
      </div>

      {runsTest(step.type) && (
        <div>
          <label className="flex items-center gap-2 text-sm font-semibold">
            <input type="checkbox" className="form-check-input" checked={step.type === 'POLL'}
              disabled={step.type === 'REQUEST' && !canPoll}
              onChange={(e) => onChange(e.target.checked
                ? { type: 'POLL', pollIntervalSec: step.pollIntervalSec || '2', pollTimeoutSec: step.pollTimeoutSec || '30' }
                : { type: 'REQUEST', untilCondition: '', pollIntervalSec: '', pollTimeoutSec: '' })} />
            Koşul sağlanana kadar tekrarla (sorgula)
          </label>
          <p className="mt-1 mb-2 text-xs text-muted">
            {canPoll
              ? 'Asenkron bir işlemin bitmesini beklemek için: ör. ödeme COMPLETED olana kadar her 2 sn sor.'
              : 'Yalnızca GET, HEAD ve OPTIONS testleri tekrarlanabilir: veriyi değiştiren istek her seferinde işlemi yeniden yapardı.'}
          </p>
          {step.type === 'POLL' && (
            <div className="flex flex-col gap-2">
              <div className="flex flex-wrap items-center gap-1 text-sm text-muted">
                Her
                {/* step="any": 1.5 sn gibi değerler de geçerli. */}
                <input type="number" className="form-control form-control-sm w-16" value={step.pollIntervalSec} min={1}
                  max={60} step="any" onChange={(e) => onChange({ pollIntervalSec: e.target.value })}
                  aria-label={`${label}: sorgular arası bekleme (sn)`} />
                sn'de bir, en fazla
                <input type="number" className="form-control form-control-sm w-16" value={step.pollTimeoutSec} min={1}
                  max={300} step="any" onChange={(e) => onChange({ pollTimeoutSec: e.target.value })}
                  aria-label={`${label}: en uzun sorgulama süresi (sn)`} />
                sn
              </div>
              <div>
                <span className="mb-1 block text-xs font-semibold">Bitiş koşulu</span>
                <FormulaInput className="w-full" value={step.untilCondition} onChange={(untilCondition) => onChange({ untilCondition })}
                  // Bitiş koşulu her yanıttan sonra hesaplanır: adımın kendi çıktıları da kullanılabilir.
                  variables={[...new Set([...variables, ...stepOutputs(flowStep).map((o) => `steps.${step.key}.${o}`)])]}
                  examples={pollExamples(step.key, testCase)} placeholder={`{{steps.${step.key}.status}} == 'COMPLETED'`}
                  ariaLabel={`${label}: sorgulamanın bitiş koşulu`} />
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
