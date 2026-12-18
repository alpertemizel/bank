import { Plus, X } from 'lucide-react'
import { useState } from 'react'
import FormulaInput from '../FormulaInput'

// Formül yazmadan koşul kurma (Faz 7): "alan / işlem / değer" satırları, "ve" ya da "veya" ile birleşir.
// Sonuç yine formül metnidir ({{data.tip}} == 'EFT' && {{data.tutar}} > 1000); backend'e giden değişmez.
// Görsel düzene sığmayan bir koşul (parantez, fonksiyon, aritmetik) formül olarak düzenlenir.
export const OPERATORS = [
  { op: '==', label: 'eşittir' },
  { op: '!=', label: 'eşit değil' },
  { op: '>', label: 'büyüktür' },
  { op: '>=', label: 'büyük ya da eşit' },
  { op: '<', label: 'küçüktür' },
  { op: '<=', label: 'küçük ya da eşit' },
] as const

type Operator = (typeof OPERATORS)[number]['op']
export type Rule = { variable: string; op: Operator; value: string }
export type Rules = { join: '&&' | '||'; rules: Rule[] }

// Değerin formüldeki yazımı: sayı, true/false/null ve {{değişken}} olduğu gibi; diğerleri metin, tırnaklı.
function literal(value: string): string {
  const v = value.trim()
  if (/^-?\d+(\.\d+)?$/.test(v) || v === 'true' || v === 'false' || v === 'null' || /^\{\{[^}]+}}$/.test(v)) return v
  return v.includes("'") ? `"${v}"` : `'${v}'`
}

// Satırları formüle çevirir. Değişkeni seçilmemiş satır atlanır.
export function buildFormula({ join, rules }: Rules): string {
  return rules
    .filter((r) => r.variable !== '')
    .map((r) => `{{${r.variable}}} ${r.op} ${literal(r.value)}`)
    .join(` ${join} `)
}

const RULE = /^\{\{\s*([^{}\s]+)\s*}}\s*(==|!=|>=|<=|>|<)\s*(.+)$/

// Formülü satırlara çevirmeyi dener; görsel düzene sığmıyorsa null. Boş formül: tek boş satır.
export function parseFormula(formula: string): Rules | null {
  const text = formula.trim()
  if (text === '') return { join: '&&', rules: [{ variable: '', op: '==', value: '' }] }
  if (/[()]/.test(text) || (text.includes('&&') && text.includes('||'))) return null
  const join = text.includes('||') ? '||' : '&&'
  const rules: Rule[] = []
  for (const part of text.split(join)) {
    const m = RULE.exec(part.trim())
    if (!m) return null
    let value = m[3].trim()
    const quoted = /^'([^']*)'$/.exec(value) ?? /^"([^"]*)"$/.exec(value)
    if (quoted) {
      value = quoted[1]
    } else if (!/^-?\d+(\.\d+)?$/.test(value) && !['true', 'false', 'null'].includes(value) && !/^\{\{[^}]+}}$/.test(value)) {
      return null
    }
    rules.push({ variable: m[1], op: m[2] as Operator, value })
  }
  return { join, rules }
}

export default function ConditionBuilder({ value, onChange, variables, examples, ariaLabel }: {
  value: string
  onChange: (formula: string) => void
  variables: string[]
  examples: string[]
  ariaLabel: string
}) {
  const parsed = parseFormula(value)
  // Görsel düzene sığmayan koşul formül kutusunda açılır; kullanıcı yine de formüle geçebilir.
  const [mode, setMode] = useState<'visual' | 'formula'>(parsed ? 'visual' : 'formula')
  // Satırlar ayrıca tutulur: değişkeni henüz seçilmemiş yeni satır formüle girmez, ama ekranda kalmalı.
  // (Başka adım seçilince bileşen key ile yeniden kurulur; satırlar o adımın koşulundan okunur.)
  const [draft, setDraft] = useState<Rules | null>(parsed)
  const rules = draft ?? { join: '&&' as const, rules: [] }
  const visual = mode === 'visual' && draft !== null

  function update(next: Rules) {
    setDraft(next)
    onChange(buildFormula(next))
  }

  function showVisual() {
    setDraft(parseFormula(value))
    setMode('visual')
  }

  function setRule(i: number, changes: Partial<Rule>) {
    update({ ...rules, rules: rules.rules.map((r, k) => (k === i ? { ...r, ...changes } : r)) })
  }

  return (
    <div>
      <div className="mb-2 flex items-center gap-1 text-xs" role="group" aria-label="Koşul düzenleme biçimi">
        <button type="button" className={`btn btn-sm ${visual ? 'btn-primary' : 'btn-outline-neutral'}`}
          onClick={showVisual} disabled={parsed === null}
          title={parsed === null ? 'Bu koşul görsel düzenleyiciye sığmıyor (parantez, fonksiyon ya da hesap var)' : undefined}>
          Seçerek
        </button>
        <button type="button" className={`btn btn-sm ${!visual ? 'btn-primary' : 'btn-outline-neutral'}`}
          onClick={() => setMode('formula')}>
          Formül
        </button>
      </div>

      {visual ? (
        <div className="flex flex-col gap-2">
          {rules.rules.map((rule, i) => (
            <div key={i} className="flex flex-col gap-1 rounded-md bg-subtle p-2">
              {i > 0 && (
                <select className="form-select form-select-sm w-24" value={rules.join}
                  onChange={(e) => update({ ...rules, join: e.target.value as Rules['join'] })} aria-label="Birleştirme">
                  <option value="&&">ve</option>
                  <option value="||">veya</option>
                </select>
              )}
              <div className="flex items-center gap-1">
                <select className="form-select form-select-sm min-w-0 flex-1 font-mono" value={rule.variable}
                  onChange={(e) => setRule(i, { variable: e.target.value })} aria-label={`${ariaLabel}: ${i + 1}. değişken`}>
                  <option value="">Değişken seçin</option>
                  {/* Kayıtlı koşulun değişkeni artık listede yoksa (adım silinmiş) yine görünsün. */}
                  {[...new Set([...variables, ...(rule.variable ? [rule.variable] : [])])].map((v) => (
                    <option key={v} value={v}>{v}</option>
                  ))}
                </select>
                {rules.rules.length > 1 && (
                  <button type="button" className="btn btn-icon btn-sm" aria-label={`${i + 1}. kuralı sil`}
                    onClick={() => update({ ...rules, rules: rules.rules.filter((_, k) => k !== i) })}>
                    <X size={14} />
                  </button>
                )}
              </div>
              <div className="flex items-center gap-1">
                <select className="form-select form-select-sm w-40" value={rule.op}
                  onChange={(e) => setRule(i, { op: e.target.value as Operator })} aria-label={`${ariaLabel}: ${i + 1}. işlem`}>
                  {OPERATORS.map((o) => <option key={o.op} value={o.op}>{o.label} ({o.op})</option>)}
                </select>
                <input className="form-control form-control-sm min-w-0 flex-1" value={rule.value}
                  onChange={(e) => setRule(i, { value: e.target.value })} placeholder="EFT, 1000, true"
                  aria-label={`${ariaLabel}: ${i + 1}. değer`} />
              </div>
            </div>
          ))}
          <div className="flex items-center justify-between">
            <button type="button" className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
              onClick={() => update({ ...rules, rules: [...rules.rules, { variable: '', op: '==', value: '' }] })}>
              <Plus size={14} /> Kural ekle
            </button>
            {value.trim() !== '' && (
              <button type="button" className="btn btn-text-danger btn-sm"
                onClick={() => update({ join: '&&', rules: [{ variable: '', op: '==', value: '' }] })}>
                Koşulu kaldır
              </button>
            )}
          </div>
          {value.trim() !== '' && <code className="block text-xs break-all text-muted">{value}</code>}
        </div>
      ) : (
        <FormulaInput className="w-full" value={value} onChange={onChange} variables={variables} examples={examples}
          placeholder="{{data.tip}} == 'EFT'" ariaLabel={ariaLabel} />
      )}
    </div>
  )
}
