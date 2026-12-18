import { Plus, X } from 'lucide-react'
import type {
  Assertion,
  AssertionOperator,
  AssertionType,
  Extraction,
  ExtractionSource,
} from '../api/testCases'
import FormulaInput from './FormulaInput'
import VariableGuide from './VariableGuide'
import { NAME_PATTERN } from './runVariables'

// Ekranda görünen adlar. Record<A, B>: A'nın her değeri için bir B; biri eksik kalırsa derleme hatası.
export const assertionTypeLabels: Record<AssertionType, string> = {
  STATUS: 'Durum kodu',
  RESPONSE_TIME: 'Yanıt süresi (ms)',
  HEADER: 'Başlık',
  JSON_PATH: 'JSON alanı',
  BODY: 'Gövde',
}

export const operatorLabels: Record<AssertionOperator, string> = {
  EQUALS: '=',
  NOT_EQUALS: '≠',
  CONTAINS: 'içerir',
  NOT_CONTAINS: 'içermez',
  EXISTS: 'var',
  NOT_EXISTS: 'yok',
  LESS_THAN: '<',
  GREATER_THAN: '>',
  MATCHES: 'regex',
}

const ALL_OPERATORS = Object.keys(operatorLabels) as AssertionOperator[]

// Her türde anlamlı karşılaştırmalar; backend'deki AssertionRules ile aynı kural.
const operatorsByType: Record<AssertionType, AssertionOperator[]> = {
  STATUS: ['EQUALS', 'NOT_EQUALS', 'LESS_THAN', 'GREATER_THAN'],
  RESPONSE_TIME: ['LESS_THAN'],
  HEADER: ALL_OPERATORS,
  JSON_PATH: ALL_OPERATORS,
  BODY: ['CONTAINS', 'NOT_CONTAINS', 'MATCHES'],
}

const targetPlaceholder: Partial<Record<AssertionType, string>> = {
  HEADER: 'Content-Type',
  JSON_PATH: '$.data.status',
}

function needsTarget(type: AssertionType): boolean {
  return type === 'HEADER' || type === 'JSON_PATH'
}

function needsExpected(operator: AssertionOperator): boolean {
  return operator !== 'EXISTS' && operator !== 'NOT_EXISTS'
}

// Beklenen değeri formülle hesaplanabilen karşılaştırmalar; backend'deki AssertionRules.FORMULA ile aynı.
const FORMULA_OPERATORS: AssertionOperator[] = ['EQUALS', 'NOT_EQUALS', 'LESS_THAN', 'GREATER_THAN']

function canUseFormula(operator: AssertionOperator): boolean {
  return FORMULA_OPERATORS.includes(operator)
}

// ƒx kutusunun hazır örnekleri.
const FORMULA_EXAMPLES = [
  '{{steps.once.bakiye}} - {{data.tutar}}',
  'round({{tutar}} * 1.18, 2)',
  'max({{limit}}, 1000)',
]

type Props = {
  assertions: Assertion[]
  extractions: Extraction[]
  onAssertionsChange: (assertions: Assertion[]) => void
  onExtractionsChange: (extractions: Extraction[]) => void
  // ƒx kutusunda önerilecek değişkenler ({{ }} olmadan): testin isteğinde kullandıkları. Yanıttan çekilenler
  // buraya ayrıca eklenir.
  variables?: string[]
}

// Test case'in beklenen sonuçları (doğrulamalar) ve yanıttan çekilecek değişkenler.
// KeyValueEditor gibi "kontrollü bileşen": listeleri üst bileşen tutar, burası yalnızca düzenler.
export default function AssertionsEditor({
  assertions,
  extractions,
  onAssertionsChange,
  onExtractionsChange,
  variables = [],
}: Props) {
  // Önce yanıttan çekilenler (doğrulamada en çok bunlar kullanılır), sonra isteğin kullandıkları; tekrarsız.
  const formulaVariables = [
    ...new Set([...extractions.map((e) => e.variable.trim()).filter((v) => NAME_PATTERN.test(v)), ...variables]),
  ]

  function updateAssertion(index: number, changes: Partial<Assertion>) {
    onAssertionsChange(
      assertions.map((assertion, i) => {
        if (i !== index) return assertion
        const next = { ...assertion, ...changes }
        // Tür değiştiyse ve seçili karşılaştırma yeni türde geçerli değilse ilk geçerliye dön.
        if (!operatorsByType[next.type].includes(next.operator)) {
          next.operator = operatorsByType[next.type][0]
        }
        if (!needsTarget(next.type)) next.target = null
        if (!needsExpected(next.operator)) next.expected = null
        if (!canUseFormula(next.operator)) next.formula = false
        return next
      }),
    )
  }

  function updateExtraction(index: number, changes: Partial<Extraction>) {
    onExtractionsChange(extractions.map((e, i) => (i === index ? { ...e, ...changes } : e)))
  }

  return (
    <div className="flex flex-col gap-6">
      <div>
        <h3 className="mb-1 text-sm font-semibold">Doğrulamalar</h3>
        <p className="mb-2 text-xs text-muted">
          Hepsi geçerse test başarılı sayılır. Beklenen değerde {'{{değişken}}'} kullanılabilir.{' '}
          <strong className="font-semibold">ƒx</strong> açıkken beklenen değer formülle hesaplanır, ör.{' '}
          <code>{'{{steps.once.bakiye}} - {{data.tutar}}'}</code>. Formülde + − * / ( ), == != &lt; &gt; &amp;&amp; ||
          ve round(x, 2), abs, min, max kullanılabilir.
        </p>
        <div className="flex flex-col gap-2">
          {assertions.map((assertion, index) => (
            <div key={index} className="flex items-start gap-2">
              <select
                className="form-select form-select-sm w-40 shrink-0"
                value={assertion.type}
                onChange={(e) => updateAssertion(index, { type: e.target.value as AssertionType })}
                aria-label="Doğrulama türü"
              >
                {(Object.keys(assertionTypeLabels) as AssertionType[]).map((type) => (
                  <option key={type} value={type}>{assertionTypeLabels[type]}</option>
                ))}
              </select>
              {needsTarget(assertion.type) && (
                <input
                  className="form-control form-control-sm min-w-0 flex-1 font-mono"
                  value={assertion.target ?? ''}
                  onChange={(e) => updateAssertion(index, { target: e.target.value })}
                  placeholder={targetPlaceholder[assertion.type]}
                  aria-label="Hedef"
                />
              )}
              <select
                className="form-select form-select-sm w-24 shrink-0"
                value={assertion.operator}
                onChange={(e) => updateAssertion(index, { operator: e.target.value as AssertionOperator })}
                aria-label="Karşılaştırma"
              >
                {operatorsByType[assertion.type].map((op) => (
                  <option key={op} value={op}>{operatorLabels[op]}</option>
                ))}
              </select>
              {canUseFormula(assertion.operator) && (
                // aria-pressed: ekran okuyuculara bunun basılı/basılı değil durumu olan bir anahtar olduğunu söyler.
                <button
                  type="button"
                  className={`btn btn-sm shrink-0 font-serif italic ${assertion.formula ? 'btn-primary' : 'btn-outline-neutral'}`}
                  aria-pressed={assertion.formula === true}
                  onClick={() => updateAssertion(index, { formula: !assertion.formula })}
                  title="Formül: beklenen değeri hesapla"
                  aria-label="Formül"
                >
                  ƒx
                </button>
              )}
              {needsExpected(assertion.operator) && assertion.formula ? (
                // Formüller uzun olur: formül açıkken bu kutu hedef kutusunun iki katı yer alır (flex-[2]).
                <FormulaInput
                  className="flex-[2]"
                  value={assertion.expected ?? ''}
                  onChange={(expected) => updateAssertion(index, { expected })}
                  variables={formulaVariables}
                  examples={FORMULA_EXAMPLES}
                  placeholder="{{steps.once.bakiye}} - {{data.tutar}}"
                  ariaLabel="Beklenen değerin formülü"
                />
              ) : needsExpected(assertion.operator) ? (
                <input
                  className="form-control form-control-sm min-w-0 flex-1 font-mono"
                  value={assertion.expected ?? ''}
                  onChange={(e) => updateAssertion(index, { expected: e.target.value })}
                  placeholder="beklenen"
                  aria-label="Beklenen değer"
                />
              ) : (
                <span className="flex-1" />
              )}
              <button
                type="button"
                className="btn btn-text-danger btn-sm"
                onClick={() => onAssertionsChange(assertions.filter((_, i) => i !== index))}
                aria-label="Doğrulamayı sil"
              >
                <X size={16} />
              </button>
            </div>
          ))}
          <div>
            <button
              type="button"
              className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
              onClick={() =>
                onAssertionsChange([
                  ...assertions,
                  // İlk doğrulama genelde "durum 200"; sonrakiler JSON alanı.
                  assertions.length === 0
                    ? { type: 'STATUS', target: null, operator: 'EQUALS', expected: '200' }
                    : { type: 'JSON_PATH', target: '$.', operator: 'EQUALS', expected: '' },
                ])
              }
            >
              <Plus size={16} /> Doğrulama ekle
            </button>
          </div>
        </div>
      </div>

      <div>
        <h3 className="mb-1 text-sm font-semibold">Değişken çekme</h3>
        <p className="mb-2 text-xs text-muted">
          Yanıttaki değeri değişkene yazar; sonraki isteklerde {'{{ad}}'}, senaryoda{' '}
          {'{{steps.adimAnahtari.ad}}'} olarak kullanılır.
        </p>
        <div className="flex flex-col gap-2">
          {extractions.map((extraction, index) => (
            <div key={index} className="flex gap-2">
              <input
                className="form-control form-control-sm w-40 shrink-0 font-mono"
                value={extraction.variable}
                onChange={(e) => updateExtraction(index, { variable: e.target.value })}
                placeholder="paymentId"
                aria-label="Değişken adı"
              />
              <select
                className="form-select form-select-sm w-32 shrink-0"
                value={extraction.source}
                onChange={(e) => updateExtraction(index, { source: e.target.value as ExtractionSource })}
                aria-label="Kaynak"
              >
                <option value="JSON_PATH">JSON alanı</option>
                <option value="HEADER">Başlık</option>
              </select>
              <input
                className="form-control form-control-sm min-w-0 flex-1 font-mono"
                value={extraction.expression}
                onChange={(e) => updateExtraction(index, { expression: e.target.value })}
                placeholder={extraction.source === 'JSON_PATH' ? '$.data.id' : 'Location'}
                aria-label="İfade"
              />
              <label
                className="flex shrink-0 items-center gap-1 text-sm"
                title="Değer yanıtta yoksa test kalmaz, değişken boş kalır. Ör. transfer reddedilince transactionId gelmez."
              >
                <input
                  type="checkbox"
                  className="form-check-input"
                  checked={extraction.optional ?? false}
                  onChange={(e) => updateExtraction(index, { optional: e.target.checked })}
                />
                İsteğe bağlı
              </label>
              <button
                type="button"
                className="btn btn-text-danger btn-sm"
                onClick={() => onExtractionsChange(extractions.filter((_, i) => i !== index))}
                aria-label="Değişkeni sil"
              >
                <X size={16} />
              </button>
            </div>
          ))}
          <div>
            <button
              type="button"
              className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
              onClick={() => onExtractionsChange([...extractions, { variable: '', source: 'JSON_PATH', expression: '$.' }])}
            >
              <Plus size={16} /> Değişken ekle
            </button>
          </div>
          {/* {{...}} yardımı değişkenlerin tanımlandığı yerin hemen altında. */}
          <VariableGuide />
        </div>
      </div>
    </div>
  )
}
