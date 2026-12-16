// Senaryo, takım ve zamanlama ekranlarının ortak değişken yardımcıları.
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

// Backend'deki Variables.SECRET_NAME ile aynı: bu adlar sır sayılır, varsayılan olarak kaydedilemez.
const SECRET_NAME = /(token|password|passwd|secret|api_?key|credential|cvv)/i

export function isSecretName(name: string): boolean {
  return SECRET_NAME.test(name)
}

// Metindeki {{ad}} yer tutucularının adları. "g" bayrağı: ilk eşleşmede durma, hepsini bul.
// Backend'deki Variables.PLACEHOLDER ile aynı: düz ad, $'lı hazır değişken ya da data.sutun (veri seti).
function namesIn(text: string | null | undefined): string[] {
  if (!text) return []
  return [...text.matchAll(/\{\{\s*(\$?[A-Za-z_][A-Za-z0-9_]*|data\.[A-Za-z_][A-Za-z0-9_]*)\s*}}/g)].map((m) => m[1])
}

const DATA_PREFIX = 'data.'

// {{data.amount}} gibi, değeri veri setinin satırından gelen bir ad mı?
export function isDataName(name: string): boolean {
  return name.startsWith(DATA_PREFIX)
}

// Bir testin isteğinde kullandığı değişkenler (path, query, başlık, gövde).
type VariableSource = {
  pathParams: Record<string, string>
  queryParams: NameValue[]
  headers: NameValue[]
  body: string | null
  assertions: { expected: string | null }[]
  extractions: { variable: string }[]
}

// Senaryonun ya da takımın dışarıdan istediği değişkenler; backend'deki InputVariables'ın aynısı. Form
// kaydedilmeden önce (yeni kayıtta da) hesaplanabilsin diye burada da var.
// chained = true (senaryo): bir adımın yanıttan çektiği değişken sonraki adımlarda bilinir.
// chained = false (takım): testler bağımsız, her test sıfırdan başlar.
// {{data.x}} adları da döner; senaryo/takım için onları çağıran ayıklar (değerleri veri setinden gelir).
function collectInputs(testCases: VariableSource[], chained: boolean): string[] {
  const inputs = new Set<string>()
  const known = new Set<string>()
  for (const tc of testCases) {
    if (!chained) known.clear()
    const add = (names: string[]) =>
      names.filter((n) => !n.startsWith('$') && !known.has(n)).forEach((n) => inputs.add(n))
    add(requestNames(tc))
    tc.extractions.forEach((e) => known.add(e.variable))
    tc.assertions.forEach((a) => add(namesIn(a.expected)))
  }
  return [...inputs]
}

// Testin isteğinde (path, query, başlık, gövde) geçen değişken adları.
function requestNames(tc: VariableSource): string[] {
  return [
    ...Object.values(tc.pathParams).flatMap(namesIn),
    ...tc.queryParams.flatMap((q) => namesIn(q.value)),
    ...tc.headers.flatMap((h) => namesIn(h.value)),
    ...namesIn(tc.body),
  ]
}

// Tek bir testin dışarıdan istediği değişkenler: isteğinde kullandığı ama kendisinin üretmediği {{ad}}'lar.
// Ör. "Pet'i sat" gövdesinde {{petId}} var; petId'yi "Pet oluştur" üretir. Tek başına çalışırken bunu
// kullanıcı girmeli ya da test bir senaryonun içinde çalışmalı. {{$randomInt}} gibi $'lı hazır değişkenler sayılmaz.
// {{data.amount}} da istenir: tek başına çalışan testte veri setinin bir satırı elle girilir.
export function testInputs(testCase: VariableSource): string[] {
  return collectInputs([testCase], false)
}

// Kaydederken varsayılanı girilmesi gerekenler: istenen ve sır olmayan değişkenler (sırlar kaydedilemez).
// {{data.x}} sayılmaz: onların değeri senaryoya bağlı veri setinden gelir.
export function requiredDefaults(testCases: VariableSource[], chained: boolean): string[] {
  return collectInputs(testCases, chained).filter((name) => !isSecretName(name) && !isDataName(name))
}

// Testlerin {{data.x}} ile kullandığı veri seti sütunları, ilk geçtikleri sırayla: ["amount", "currency"].
// Backend'deki InputVariables.dataColumns'un aynısı.
export function dataColumnsIn(testCases: VariableSource[]): string[] {
  const columns = new Set<string>()
  for (const tc of testCases) {
    ;[...requestNames(tc), ...tc.assertions.flatMap((a) => namesIn(a.expected))]
      .filter(isDataName)
      .forEach((name) => columns.add(name.slice(DATA_PREFIX.length)))
  }
  return [...columns]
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
