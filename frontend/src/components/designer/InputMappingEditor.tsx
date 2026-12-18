import type { StepInput } from '../../api/scenarios'

// Test adımının girdileri (Faz 7): testin kullandığı her {{değişken}} için bu adımda değerin nereden geleceği.
// Değişken elle yazılmaz, listeden seçilir: veri seti sütunu, önceki adımın çıktısı, varsayılan değişken; gerekirse
// sabit bir değer ya da şablon ("ACC-{{data.no}}") yazılır.
//
// "Otomatik" (eşleme yok): eski davranış. Önceki bir adım aynı adı yanıttan çekmişse o kullanılır; yoksa senaryonun
// varsayılan değişkeni olur.
const CUSTOM = '__custom'
const WHOLE = /^\{\{\s*([^{}\s]+)\s*}}$/

const GROUPS: { label: string; match: (v: string) => boolean }[] = [
  { label: 'Veri seti', match: (v) => v.startsWith('data.') },
  { label: 'Önceki adımların çıktıları', match: (v) => v.startsWith('steps.') },
  { label: 'Çalıştırma', match: (v) => v.startsWith('run.') },
  { label: 'Değişkenler', match: (v) => !v.includes('.') },
]

export default function InputMappingEditor({ testVariables, inputs, onChange, variables, knownBefore, defaults }: {
  // Testin kullandığı düz değişkenler
  testVariables: string[]
  inputs: StepInput[]
  onChange: (inputs: StepInput[]) => void
  // Bu adımda seçilebilecek değişkenler ({{ }} olmadan)
  variables: string[]
  // Bu adımdan önce yanıttan çekilmiş ya da atanmış düz adlar (otomatik gelenler)
  knownBefore: Set<string>
  // Varsayılanı girilmiş değişkenler
  defaults: Set<string>
}) {
  if (testVariables.length === 0) {
    return <p className="mb-0 text-sm text-muted">Bu testin girdisi yok: isteğinde {'{{değişken}}'} kullanmıyor.</p>
  }

  function set(name: string, value: string | null) {
    const others = inputs.filter((i) => i.name !== name)
    if (value === null) {
      onChange(others)
      return
    }
    // Testteki sırayı koru: ekranda ve kayıtta girdiler testteki sırayla dursun.
    const next = [...others, { name, value }]
    onChange([
      ...testVariables.flatMap((v) => next.filter((i) => i.name === v)),
      ...next.filter((i) => !testVariables.includes(i.name)),
    ])
  }

  // Testin artık kullanmadığı eşlemeler (test sonradan değişmiş): kaldırılabilsin diye ayrıca gösterilir.
  const stale = inputs.filter((i) => !testVariables.includes(i.name))

  return (
    <div className="flex flex-col gap-3">
      {testVariables.map((name) => {
        const input = inputs.find((i) => i.name === name)
        const whole = input ? WHOLE.exec(input.value.trim()) : null
        const selected = input === undefined ? '' : whole && variables.includes(whole[1]) ? whole[1] : CUSTOM
        const auto = knownBefore.has(name)
          ? 'Otomatik: önceki adımın çektiği değer'
          : defaults.has(name) ? 'Otomatik: senaryonun varsayılan değeri' : 'Otomatik: varsayılan değer girilmeli'
        return (
          <div key={name}>
            <label className="mb-1 block font-mono text-sm font-semibold" htmlFor={`input-${name}`}>{`{{${name}}}`}</label>
            <select id={`input-${name}`} className="form-select form-select-sm font-mono" value={selected}
              onChange={(e) => {
                const v = e.target.value
                set(name, v === '' ? null : v === CUSTOM ? (input && selected === CUSTOM ? input.value : '') : `{{${v}}}`)
              }}>
              <option value="">{auto}</option>
              {GROUPS.map((g) => {
                // Girdinin kendi adı listelenmez: {{hesapNo}} ← {{hesapNo}} "eşleme yok" ile aynı şey.
                const options = variables.filter((v) => g.match(v) && v !== name)
                return options.length === 0 ? null : (
                  <optgroup key={g.label} label={g.label}>
                    {options.map((v) => <option key={v} value={v}>{v}</option>)}
                  </optgroup>
                )
              })}
              <option value={CUSTOM}>Elle yaz (sabit değer ya da şablon)…</option>
            </select>
            {selected === CUSTOM && (
              <input className={`form-control form-control-sm mt-1 font-mono ${input?.value.trim() === '' ? 'is-invalid' : ''}`}
                value={input?.value ?? ''} onChange={(e) => set(name, e.target.value)} maxLength={1000}
                placeholder="ACC-1001 ya da ACC-{{data.no}}" aria-label={`${name} girdisinin değeri`} />
            )}
          </div>
        )
      })}
      {stale.map((i) => (
        <div key={i.name} className="flex items-center justify-between gap-2 text-sm text-danger">
          <span>
            <code>{`{{${i.name}}}`}</code> eşlenmiş ama test artık kullanmıyor.
          </span>
          <button type="button" className="btn btn-text-danger btn-sm" onClick={() => onChange(inputs.filter((x) => x !== i))}>
            Kaldır
          </button>
        </div>
      ))}
    </div>
  )
}
