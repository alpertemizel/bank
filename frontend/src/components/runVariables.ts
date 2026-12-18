// Senaryo, takım ve zamanlama ekranlarının ortak değişken yardımcıları.
// Backend'deki variable paketinin (VariableRef, Placeholders) ve InputVariables'ın aynısı: form kaydedilmeden
// önce (yeni kayıtta da) hesaplanabilsin, kullanıcı hatayı Kaydet'e basmadan görsün diye burada da var.
import type { NameValue } from '../api/explorer'

// Dışarıdan değişken isteyen her şey (senaryo, takım): backend ikisinde de aynı iki alanı döner.
export type NeedsVariables = {
  // Varsayılan başlangıç değişkenleri; çalıştırırken girilen değer bunların üzerine yazar.
  defaultVariables: Record<string, string>
  // Çalıştırırken dışarıdan verilmesi gereken değişkenler.
  inputVariables: string[]
}

// Ad-değer satırlarını backend'in beklediği nesneye çevirir: [{name: "a", value: "1"}] → {"a": "1"}.
// Adı ya da değeri boş satırlar gönderilmez: boş değer "girilmedi" demek, backend varsa varsayılanı kullanır.
export function toRecord(rows: NameValue[]): Record<string, string> {
  return Object.fromEntries(
    rows.filter((r) => r.name.trim() !== '' && r.value.trim() !== '').map((r) => [r.name.trim(), r.value]),
  )
}

// Nesneden düzenleyici satırlarına: {"a": "1"} → [{name: "a", value: "1"}].
export function toRows(values: Record<string, string>): NameValue[] {
  return Object.entries(values).map(([name, value]) => ({ name, value }))
}

// İstenip ne satırlarda değeri ne de varsayılanı olan değişkenler. Backend de aynı kuralla 400 verir;
// burada önceden hesaplayıp Çalıştır/Kaydet düğmesini kapatıyoruz ki kullanıcı hatayı önceden görsün.
export function missingInputs(target: NeedsVariables, rows: NameValue[]): string[] {
  const given = toRecord(rows)
  return target.inputVariables.filter(
    (name) => given[name] === undefined && (target.defaultVariables[name] ?? '').trim() === '',
  )
}

// Backend'deki SecretNames ile aynı: bu adlar sır sayılır, varsayılan olarak kaydedilemez ve sonuçlarda maskelenir.
const SECRET_NAME = /(token|password|passwd|secret|api_?key|credential|cvv)/i

export function isSecretName(name: string): boolean {
  return SECRET_NAME.test(name)
}

// ---- Yer tutucular ve kapsamlar ----

// Bir {{...}} başvurusunun kapsamı (bkz. backend VariableRef):
//   plain   {{musteriNo}}                  girilen / varsayılan / önceki adımın çektiği
//   data    {{data.amount}}                veri setinin satırı
//   env     {{env.currency}}               ortamın değişkeni
//   secret  {{secret.testPassword}}        ortamın gizli değişkeni
//   step    {{steps.login.accessToken}}    senaryoda "login" anahtarlı adımın çektiği
//   run     {{run.id}}                     çalıştırmanın bilgisi
//   fn      {{fn.uuid()}}                  hazır fonksiyon
//   legacy  {{$uuid}}                      eski yazım
export type RefKind = 'plain' | 'data' | 'env' | 'secret' | 'step' | 'run' | 'fn' | 'legacy' | 'invalid'

export type VariableRef = {
  kind: RefKind
  // Yazıldığı hali, boşluksuz: "steps.login.accessToken"
  raw: string
  // Kapsam içindeki ad: sütun, değişken, run alanı ya da fonksiyon adı
  name: string
  // Yalnızca step: adımın anahtarı
  stepKey?: string
}

const NAME = '[A-Za-z_][A-Za-z0-9_]*'
// Backend'deki Placeholders.PATTERN ile aynı: $'lı eski ad, fonksiyon çağrısı ya da noktalı ad.
const PLACEHOLDER = new RegExp(`\\{\\{\\s*(\\$${NAME}|fn\\.${NAME}\\([^(){}]*\\)|${NAME}(?:\\.${NAME})*)\\s*}}`, 'g')
const RUN_FIELDS = ['id', 'iteration', 'startedAt']

// Adım anahtarı ve değişken adı kuralı: harf ya da _ ile başlar; harf, rakam, _.
export const NAME_PATTERN = new RegExp(`^${NAME}$`)

export function parseRef(raw: string): VariableRef {
  if (raw.startsWith('$')) return { kind: 'legacy', raw, name: raw }
  if (raw.startsWith('fn.')) return { kind: 'fn', raw, name: raw.slice(3, raw.indexOf('(')) }
  const parts = raw.split('.')
  if (parts.length === 1) return { kind: 'plain', raw, name: raw }
  const [scope, a, b] = parts
  if (scope === 'data' && parts.length === 2) return { kind: 'data', raw, name: a }
  if (scope === 'env' && parts.length === 2) return { kind: 'env', raw, name: a }
  if (scope === 'secret' && parts.length === 2) return { kind: 'secret', raw, name: a }
  if (scope === 'steps' && parts.length === 3) return { kind: 'step', raw, name: b, stepKey: a }
  if (scope === 'run' && parts.length === 2 && RUN_FIELDS.includes(a)) return { kind: 'run', raw, name: a }
  return { kind: 'invalid', raw, name: raw }
}

// Metindeki başvurular, geçtikleri sırayla. matchAll: "g" bayraklı ifadenin TÜM eşleşmeleri.
export function refsIn(text: string | null | undefined): VariableRef[] {
  if (!text || !text.includes('{{')) return []
  return [...text.matchAll(PLACEHOLDER)].map((m) => parseRef(m[1].replace(/\s+/g, '')))
}

// Bir testin isteğinde ve doğrulamalarında kullandıkları (path, query, başlık, gövde / beklenen değerler).
type VariableSource = {
  pathParams: Record<string, string>
  queryParams: NameValue[]
  headers: NameValue[]
  body: string | null
  assertions: { expected: string | null }[]
  extractions: { variable: string }[]
}

function requestRefs(tc: VariableSource): VariableRef[] {
  return [
    ...Object.values(tc.pathParams).flatMap(refsIn),
    ...tc.queryParams.flatMap((q) => refsIn(q.value)),
    ...tc.headers.flatMap((h) => refsIn(h.value)),
    ...refsIn(tc.body),
  ]
}

function assertionRefs(tc: VariableSource): VariableRef[] {
  return tc.assertions.flatMap((a) => refsIn(a.expected))
}

// Senaryonun ya da takımın dışarıdan istediği değişkenler: yalnızca DÜZ adlar (data, env, steps... değerleri
// başka yerden gelir). chained = true (senaryo): bir adımın yanıttan çektiği değişken sonraki adımlarda bilinir.
// chained = false (takım): testler bağımsız, her test sıfırdan başlar.
function collectInputs(testCases: VariableSource[], chained: boolean): string[] {
  const inputs = new Set<string>()
  const known = new Set<string>()
  for (const tc of testCases) {
    if (!chained) known.clear()
    const add = (refs: VariableRef[]) =>
      refs.filter((r) => r.kind === 'plain' && !known.has(r.name)).forEach((r) => inputs.add(r.name))
    add(requestRefs(tc))
    tc.extractions.forEach((e) => known.add(e.variable))
    add(assertionRefs(tc))
  }
  return [...inputs]
}

// Tek başına çalışan testin dışarıdan istedikleri: kendisinin üretmediği düz adlar, ayrıca {{data.x}} ve
// {{steps.adim.x}} (normalde veri setinden ve önceki adımdan gelirdi; tek başına çalışırken elle girilir).
// {{env.x}}, {{secret.x}}, {{run.x}}, {{fn...}} sorulmaz: değerleri ortamdan ve çalıştırmanın kendisinden gelir.
export function testInputs(testCase: VariableSource): string[] {
  const inputs = new Set(collectInputs([testCase], false))
  ;[...requestRefs(testCase), ...assertionRefs(testCase)]
    .filter((r) => r.kind === 'data' || r.kind === 'step')
    .forEach((r) => inputs.add(r.raw))
  return [...inputs]
}

// Testin kullandığı düz değişkenler ({{hesapNo}}), ilk geçtikleri sırayla: senaryo adımında eşlenebilecek girdiler.
// Backend ScenarioService.checkInputs da bu listeye bakar.
export function testPlainVariables(testCase: VariableSource): string[] {
  return [
    ...new Set([...requestRefs(testCase), ...assertionRefs(testCase)].filter((r) => r.kind === 'plain').map((r) => r.name)),
  ]
}

// Kaydederken varsayılanı girilmesi gerekenler: istenen ve sır olmayan değişkenler (sırlar kaydedilemez).
export function requiredDefaults(testCases: VariableSource[], chained: boolean): string[] {
  return collectInputs(testCases, chained).filter((name) => !isSecretName(name))
}

// Testlerin {{data.x}} ile kullandığı veri seti sütunları, ilk geçtikleri sırayla: ["amount", "currency"].
export function dataColumnsIn(testCases: VariableSource[]): string[] {
  const columns = new Set<string>()
  for (const tc of testCases) {
    ;[...requestRefs(tc), ...assertionRefs(tc)].filter((r) => r.kind === 'data').forEach((r) => columns.add(r.name))
  }
  return [...columns]
}

// Testlerin {{steps.adim.x}} başvuruları, yazıldıkları haliyle (takımda kullanılamazlar).
export function stepRefsIn(testCases: VariableSource[]): string[] {
  const refs = new Set<string>()
  for (const tc of testCases) {
    ;[...requestRefs(tc), ...assertionRefs(tc)].filter((r) => r.kind === 'step').forEach((r) => refs.add(r.raw))
  }
  return [...refs]
}

// ---- Senaryo adımları ----
// Backend'deki ScenarioService.RunStep ve checkStepRefs kurallarının aynısı; form kaydedilmeden hesaplanır.

// Formdaki bir adımın değişken açısından görünümü. testCase yalnızca test çalıştıran adımda (seçili test
// bulunduysa); untilCondition yalnızca sorgula adımında anlamlı.
export type FlowStep = {
  key: string
  type: 'REQUEST' | 'DELAY' | 'SET_VARIABLE' | 'POLL'
  condition: string
  untilCondition: string
  testCase: VariableSource | null
  assignments: { name: string; formula: string }[]
  // Test adımında girdi eşlemeleri (Faz 7): testin {{name}}'ine bu adımda value şablonunun değeri verilir.
  inputs: { name: string; value: string }[]
}

// Her test adımının otomatik çıktısı: yanıtın HTTP durum kodu (backend TestRunner.HTTP_STATUS).
export const HTTP_STATUS = 'httpStatus'

// Adımın sonraki adımlara verdiği değerlerin adları ({{steps.anahtar.ad}} içindeki "ad").
export function stepOutputs(step: FlowStep): string[] {
  if (step.type === 'REQUEST' || step.type === 'POLL') {
    return [...new Set([HTTP_STATUS, ...(step.testCase?.extractions.map((e) => e.variable) ?? [])])]
  }
  if (step.type === 'SET_VARIABLE') {
    return step.assignments.map((a) => a.name.trim()).filter((n) => NAME_PATTERN.test(n))
  }
  return []
}

// Adımda sırayla kullanılan başvurular ve ardından bilinir hale gelen düz adlar (backend InputVariables.Segment).
// selfAllowed: yalnızca doğrulamalar ve sorgulamanın bitme koşulu adımın kendi çıktısını kullanabilir (yanıt
// geldikten sonra hesaplanırlar).
type Segment = { refs: VariableRef[]; produces: string[]; selfAllowed: boolean }

function segmentsOf(step: FlowStep): Segment[] {
  const segments: Segment[] = [{ refs: refsIn(step.condition), produces: [], selfAllowed: false }]
  if ((step.type === 'REQUEST' || step.type === 'POLL') && step.testCase) {
    const extracted = step.testCase.extractions.map((e) => e.variable)
    // Girdi eşlemesi (Faz 7): önce eşleme değerlerinin başvuruları; testin eşlenen düz değişkenleri dışarıdan
    // istenmez (değerleri eşlemeden gelir).
    const mapped = new Set(step.inputs.map((i) => i.name))
    const notMapped = (refs: VariableRef[]) => refs.filter((r) => !(r.kind === 'plain' && mapped.has(r.name)))
    segments.push({ refs: step.inputs.flatMap((i) => refsIn(i.value)), produces: [], selfAllowed: false })
    segments.push({ refs: notMapped(requestRefs(step.testCase)), produces: extracted, selfAllowed: false })
    segments.push({ refs: notMapped(assertionRefs(step.testCase)), produces: [], selfAllowed: true })
  }
  if (step.type === 'POLL') {
    segments.push({ refs: refsIn(step.untilCondition), produces: [], selfAllowed: true })
  }
  if (step.type === 'SET_VARIABLE') {
    for (const a of step.assignments) {
      segments.push({ refs: refsIn(a.formula), produces: [a.name.trim()], selfAllowed: false })
    }
  }
  return segments
}

// Senaryonun dışarıdan istediği, varsayılanı girilmesi gereken düz adlar: adımlarda (koşul, istek, doğrulama,
// atama) kullanılıp önceki bir adımca çekilmeyen ya da atanmayanlar. Sırlar kaydedilemediği için listede yok.
export function scenarioInputs(steps: FlowStep[]): string[] {
  const inputs = new Set<string>()
  const known = new Set<string>()
  for (const segment of steps.flatMap(segmentsOf)) {
    segment.refs.filter((r) => r.kind === 'plain' && !known.has(r.name)).forEach((r) => inputs.add(r.name))
    segment.produces.forEach((name) => known.add(name))
  }
  return [...inputs].filter((name) => !isSecretName(name))
}

// Adımların {{data.x}} ile kullandığı veri seti sütunları, ilk geçtikleri sırayla.
export function scenarioDataColumns(steps: FlowStep[]): string[] {
  const columns = new Set<string>()
  steps.flatMap(segmentsOf).forEach((s) => s.refs.filter((r) => r.kind === 'data').forEach((r) => columns.add(r.name)))
  return [...columns]
}

// Adımların başvuru sorunları, adım başına (backend ScenarioService.checkStepRefs ve StepRules ile aynı kural):
// - {{steps.anahtar.x}}: anahtar senaryoda olmalı, adımdan ÖNCE çalışmalı (doğrulamalarda adımın kendisi de olur)
//   ve o adımın x diye bir çıktısı olmalı.
// - Koşulda, sorgulama koşulunda ve atamada {{env.x}} / {{secret.x}} kullanılamaz (ortamları yok).
// Dönen dizinin i. elemanı i. adımın sorunları.
export function stepRefProblems(steps: FlowStep[]): string[][] {
  const indexByKey = new Map(steps.map((s, i) => [s.key, i]))
  return steps.map((step, i) => {
    const problems: string[] = []
    const seen = new Set<string>()
    for (const segment of segmentsOf(step)) {
      for (const ref of segment.refs) {
        if (ref.kind !== 'step' || seen.has(ref.raw)) continue
        seen.add(ref.raw)
        const source = indexByKey.get(ref.stepKey!)
        if (source === undefined) {
          problems.push(`{{${ref.raw}}}: '${ref.stepKey}' anahtarlı adım yok`)
        } else if (source > i || (source === i && !segment.selfAllowed)) {
          problems.push(`{{${ref.raw}}}: '${ref.stepKey}' adımı ${source === i ? 'bu adımın kendisi' : 'bu adımdan sonra'}`)
        } else if (!stepOutputs(steps[source]).includes(ref.name)) {
          const outputs = stepOutputs(steps[source])
          problems.push(
            `{{${ref.raw}}}: '${ref.stepKey}' adımının '${ref.name}' diye bir çıktısı yok` +
              (outputs.length > 0 ? ` (çıktıları: ${outputs.join(', ')})` : ''),
          )
        }
      }
    }
    const formulaRefs = [
      ...refsIn(step.condition),
      ...(step.type === 'SET_VARIABLE' ? step.assignments.flatMap((a) => refsIn(a.formula)) : []),
      ...(step.type === 'POLL' ? refsIn(step.untilCondition) : []),
    ]
    for (const ref of formulaRefs.filter((r) => r.kind === 'env' || r.kind === 'secret')) {
      problems.push(`{{${ref.raw}}}: ortam değişkenleri koşulda, sorgulama koşulunda ve atamada kullanılamaz`)
    }
    // Girdi eşlemesi (backend StepRules.inputs ve ScenarioService.checkInputs ile aynı).
    if ((step.type === 'REQUEST' || step.type === 'POLL') && step.testCase) {
      const used = testPlainVariables(step.testCase)
      for (const input of step.inputs) {
        if (!used.includes(input.name)) problems.push(`'${input.name}' girdisini test kullanmıyor`)
        if (input.value.trim() === '') problems.push(`'${input.name}' girdisinin değeri boş`)
        for (const ref of refsIn(input.value)) {
          if (ref.kind === 'env' || ref.kind === 'secret') {
            problems.push(`{{${ref.raw}}}: ortam değişkenleri girdi eşlemesinde kullanılamaz (testin kendisinde kullanılır)`)
          } else if (ref.kind === 'invalid') {
            problems.push(`{{${ref.raw}}}: geçersiz değişken`)
          }
        }
      }
    }
    return problems
  })
}

// i. adımdan önce bilinen değişkenler ({{ }} olmadan): önceki adımların çıktıları ({{steps.x.y}}) ve
// yanıttan çekilen / atanan düz adlar. Formül kutusunun değişken çiplerinde gösterilir.
export function variablesBefore(steps: FlowStep[], index: number): string[] {
  const earlier = steps.slice(0, index)
  const stepVars = earlier.flatMap((s) => stepOutputs(s).map((o) => `steps.${s.key}.${o}`))
  // httpStatus yalnızca {{steps.x.httpStatus}} olarak var; düz {{httpStatus}} diye bir değişken yok.
  const plain = earlier.flatMap((s) =>
    stepOutputs(s).filter((o) => o !== HTTP_STATUS || (s.type !== 'REQUEST' && s.type !== 'POLL')),
  )
  return [...new Set([...stepVars, ...plain])]
}

// Adım anahtarı önerisi, testin adından (backend StepKeys.fromName ile aynı): "Token al" → "tokenAl",
// "Ödeme oluştur" → "odemeOlustur", "GET pet by ID" → "getPetById".
const TURKISH: Record<string, string> = { ç: 'c', Ç: 'C', ğ: 'g', Ğ: 'G', ı: 'i', İ: 'I', ö: 'o', Ö: 'O', ş: 's', Ş: 'S', ü: 'u', Ü: 'U' }

export function keyFromName(name: string): string {
  const ascii = name.replace(/[çÇğĞıİöÖşŞüÜ]/g, (c) => TURKISH[c])
  let key = ''
  for (const part of ascii.split(/[^A-Za-z0-9]+/)) {
    if (!part) continue
    const word = part === part.toUpperCase() ? part.toLowerCase() : part
    key += (key ? word[0].toUpperCase() : word[0].toLowerCase()) + word.slice(1)
  }
  if (!key || /^[0-9]/.test(key)) key = (key ? 'step_' : 'step') + key
  return key.slice(0, 64)
}

// Alınmamış bir anahtar: "tokenAl" alınmışsa "tokenAl2", "tokenAl3"... Büyük/küçük harf farkı sayılmaz.
export function uniqueKey(base: string, taken: string[]): string {
  const lower = new Set(taken.map((k) => k.toLowerCase()))
  let key = base
  for (let n = 2; lower.has(key.toLowerCase()); n++) {
    key = base.slice(0, 64 - String(n).length) + n
  }
  return key
}

// Kayıtlı bir senaryo/takım değişken sormadan çalışabilir mi? Varsayılanı eksik olan (sır olmayan) değişkenler.
export function missingDefaults(target: NeedsVariables): string[] {
  return target.inputVariables.filter(
    (name) => !isSecretName(name) && (target.defaultVariables[name] ?? '').trim() === '',
  )
}

// Formdaki varsayılan satırlarını istenen değişkenlere göre günceller: istenen ama satırı olmayan için boş satır
// açar; değeri boş kalmış ve artık istenmeyen satırı kaldırır (ör. adımı çıkarınca ya da sırası değişince).
// Değer yazılmış satırlara dokunmaz. Değişiklik yoksa aynı diziyi döner ki React gereksiz yere yeniden çizmesin.
export function syncRequiredRows(rows: NameValue[], required: string[]): NameValue[] {
  const kept = rows.filter((r) => r.value.trim() !== '' || required.includes(r.name.trim()))
  const names = new Set(kept.map((r) => r.name.trim()))
  const added = required.filter((n) => !names.has(n)).map((name) => ({ name, value: '' }))
  return kept.length === rows.length && added.length === 0 ? rows : [...kept, ...added]
}
