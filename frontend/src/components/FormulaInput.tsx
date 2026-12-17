import { useEffect, useRef, useState } from 'react'
import { checkFormula, type FormulaCheck } from '../api/expressions'

// Formül kutusu: doğrulamaların ƒx kutusu, senaryo adımının koşulu ve "değişken ata" formülleri bunu kullanır.
//
// - Yazarken canlı denetim: kullanıcı yazmayı bırakınca (400 ms sonra) backend formülü ayrıştırır, hata varsa
//   kutunun altında söyler: "12. karakterde: eşitlik için == yazın". Kaydetmeden önce görülsün diye.
// - Kutuya odaklanınca altında yardım açılır: hazır örnekler (tıklayınca kutuya yazılır) ve kullanılabilecek
//   değişkenler (tıklayınca imlecin olduğu yere {{ad}} eklenir). Formülü ezbere yazmak gerekmesin.
//
// "Debounce": her tuş vuruşunda istek atmak yerine yazma durduktan sonra bir kez. Zamanlayıcı her değişiklikte
// sıfırlanır (useEffect'in temizleme fonksiyonu).

type Props = {
  value: string
  onChange: (value: string) => void
  // Kutuya eklenebilecek değişkenler, {{ }} olmadan: "data.tutar", "steps.login.httpStatus", "musteriNo"
  variables?: string[]
  // Hazır örnek formüller
  examples?: string[]
  placeholder?: string
  ariaLabel: string
  // Kök öğenin sınıfları (genişlik: "flex-1", "flex-[2]", "w-full"...)
  className?: string
  invalid?: boolean
}

const CHECK_DELAY_MS = 400
// Yardım kutusunun en küçük genişliği (Tailwind min-w-72 = 18rem = 288 px).
const HELP_MIN_WIDTH_PX = 288

export default function FormulaInput({
  value,
  onChange,
  variables = [],
  examples = [],
  placeholder,
  ariaLabel,
  className = '',
  invalid = false,
}: Props) {
  const inputRef = useRef<HTMLInputElement>(null)
  const [focused, setFocused] = useState(false)
  // Kutu sayfanın sağına yakınsa yardım kutusu sağa yaslanır; yoksa ekranın dışına taşar.
  const [alignRight, setAlignRight] = useState(false)
  // Son denetimin sonucu ve hangi metin için yapıldığı: metin değiştiyse eski uyarı gösterilmez.
  const [check, setCheck] = useState<{ formula: string; result: FormulaCheck } | null>(null)

  useEffect(() => {
    const formula = value.trim()
    if (formula === '') return
    const controller = new AbortController()
    const timer = setTimeout(() => {
      checkFormula(formula, controller.signal)
        .then((result) => setCheck({ formula, result }))
        // Ağ hatası ya da iptal: uyarı gösterme; kaydederken backend zaten denetler.
        .catch(() => undefined)
    }, CHECK_DELAY_MS)
    // Temizleme: değer yine değişirse bekleyen zamanlayıcı ve uçuştaki istek iptal edilir.
    return () => {
      clearTimeout(timer)
      controller.abort()
    }
  }, [value])

  const problem =
    check && check.formula === value.trim() && !check.result.valid ? check.result.message : null

  // İmlecin olduğu yere (seçili metin varsa onun yerine) metin ekler, imleci eklenenin sonuna koyar.
  function insertAtCursor(text: string) {
    const input = inputRef.current
    const start = input?.selectionStart ?? value.length
    const end = input?.selectionEnd ?? value.length
    onChange(value.slice(0, start) + text + value.slice(end))
    // Değer React çizdikten sonra kutuya yazılır; imleci ondan sonra taşımak için bir kare bekliyoruz.
    requestAnimationFrame(() => {
      input?.focus()
      input?.setSelectionRange(start + text.length, start + text.length)
    })
  }

  const showHelp = focused && (examples.length > 0 || variables.length > 0)

  return (
    <div className={`relative min-w-0 ${className}`}>
      <input
        ref={inputRef}
        className={`form-control form-control-sm w-full font-mono ${problem || invalid ? 'is-invalid' : ''}`}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        onFocus={(e) => {
          const left = e.currentTarget.getBoundingClientRect().left
          setAlignRight(left + HELP_MIN_WIDTH_PX > document.documentElement.clientWidth - 8)
          setFocused(true)
        }}
        onBlur={() => setFocused(false)}
        placeholder={placeholder}
        aria-label={ariaLabel}
        aria-invalid={problem !== null || invalid}
        spellCheck={false}
        autoComplete="off"
        maxLength={1000}
      />
      {problem && (
        // role="alert": ekran okuyucu uyarıyı belirince okur.
        <div role="alert" className="mt-1 text-xs text-danger">{problem}</div>
      )}
      {showHelp && (
        // onMouseDown + preventDefault: çipe basınca kutu odağı kaybetmesin (yoksa yardım kapanır, imleç kaybolur).
        <div
          className={`absolute top-full ${alignRight ? 'right-0' : 'left-0'} z-20 mt-1 w-full min-w-72 rounded-md border border-subtle bg-(--viz-surface) p-2 text-xs shadow-md`}
          onMouseDown={(e) => e.preventDefault()}
        >
          {examples.length > 0 && (
            <>
              <div className="mb-1 text-muted">Örnekler (tıklayınca kutuya yazılır):</div>
              <div className="mb-2 flex flex-wrap gap-1">
                {examples.map((example) => (
                  <button
                    key={example}
                    type="button"
                    className="rounded bg-subtle px-1.5 py-0.5 font-mono hover:underline"
                    onClick={() => {
                      onChange(example)
                      requestAnimationFrame(() => inputRef.current?.focus())
                    }}
                  >
                    {example}
                  </button>
                ))}
              </div>
            </>
          )}
          {variables.length > 0 && (
            <>
              <div className="mb-1 text-muted">Değişkenler (tıklayınca imlecin yerine eklenir):</div>
              <div className="flex max-h-32 flex-wrap gap-1 overflow-y-auto">
                {variables.map((name) => (
                  <button
                    key={name}
                    type="button"
                    className="rounded border border-subtle px-1.5 py-0.5 font-mono hover:bg-subtle"
                    onClick={() => insertAtCursor(`{{${name}}}`)}
                  >
                    {`{{${name}}}`}
                  </button>
                ))}
              </div>
            </>
          )}
          <div className="mt-2 text-muted">
            İşlemler: + − * / ( ) · == != &lt; &gt; &lt;= &gt;= · &amp;&amp; || ! · round(x, 2), abs, min, max ·
            metin 'tek tırnakla'
          </div>
        </div>
      )}
    </div>
  )
}
