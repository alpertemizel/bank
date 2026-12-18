// İki anlık görüntüyü (çalıştırmada kullanılan tanımların kopyası) karşılaştırır: "önceki çalıştırmadan bu yana
// tanımda ne değişti?". Dün geçen bir senaryo bugün kalıyorsa ilk sorulacak soru bu.
//
// Yöntem: iki JSON ağacı birlikte gezilir. Nesnelerde alan alan, dizilerde sıra sıra (0. eleman 0. elemanla)
// karşılaştırılır. Testler ve ortamlar kopyada id'ye göre bir nesne içinde durur (testCases["12"]); bu yüzden araya
// bir test eklenince yalnızca "eklendi" görünür, diğerleri kaymış sayılmaz.
import type { RunKind, RunSnapshot } from '../api/runs'

export type ChangeKind = 'added' | 'removed' | 'changed'

export type SnapshotChange = {
  // Değişikliğin olduğu yer, insan diliyle: "Test: Ödeme oluştur", "2. adım", "Ortam: PayHub (DEV)".
  area: string
  // O yerin içindeki alan: "Doğrulamalar › 1 › Beklenen". Değişen şeyin kendisi bütün bir öğeyse boş.
  field: string
  kind: ChangeKind
  // JSON yazımıyla (metinler tırnaklı), kısaltılmış. Eklenende before, kaldırılanda after null.
  before: string | null
  after: string | null
}

export type SnapshotComparison = { changes: SnapshotChange[]; truncated: boolean }

// Ekranı şişirmemek için en fazla bu kadar değişiklik listelenir (regresyon farklarıyla aynı sınır).
const MAX_CHANGES = 100
const MAX_VALUE_LENGTH = 120
// Kaydetme zamanları her düzenlemede değişir; asıl değişiklik zaten kendi alanında görünür.
const IGNORED_FIELDS = new Set(['createdAt', 'updatedAt'])

// Sık geçen alan adlarının Türkçesi; listede olmayan alan adı olduğu gibi gösterilir.
const fieldLabels: Record<string, string> = {
  name: 'Ad',
  description: 'Açıklama',
  method: 'Metot',
  path: 'Yol',
  pathParams: 'Yol parametreleri',
  queryParams: 'Sorgu parametreleri',
  headers: 'Başlıklar',
  body: 'Gövde',
  assertions: 'Doğrulamalar',
  extractions: 'Çekilen değişkenler',
  expected: 'Beklenen',
  operator: 'Operatör',
  target: 'Hedef',
  type: 'Tür',
  value: 'Değer',
  formula: 'Formül',
  variable: 'Değişken',
  expression: 'İfade',
  regressionEnabled: 'Regresyon',
  regressionIgnorePaths: 'Regresyonda yok sayılanlar',
  retryAttempts: 'Tekrar deneme',
  baseUrl: 'Adres',
  credential: 'Kimlik bilgisi',
  variables: 'Değişkenler',
  secret: 'Gizli',
  condition: 'Koşul',
  stepKey: 'Anahtar',
  phase: 'Bölüm',
  delayMs: 'Bekleme (ms)',
  assignments: 'Atamalar',
  untilCondition: 'Bitiş koşulu',
  pollIntervalMs: 'Sorgu aralığı (ms)',
  pollTimeoutMs: 'En uzun süre (ms)',
  testCaseId: 'Test',
  testCaseIds: 'Testler',
  steps: 'Adımlar',
  defaultVariables: 'Varsayılan değişkenler',
  datasetId: 'Veri seti',
  columns: 'Sütunlar',
  columnTypes: 'Sütun türleri',
  rows: 'Satırlar',
}

// Anahtarları kullanıcının verdiği adlar olan haritalar (değişken adı, sütun adı...). İçlerindeki anahtar çevrilmez.
const USER_KEYED = new Set(['variables', 'defaultVariables', 'pathParams', 'columnTypes'])

type Path = (string | number)[]

export function compareSnapshots(kind: RunKind, before: RunSnapshot, after: RunSnapshot): SnapshotComparison {
  const changes: SnapshotChange[] = []
  let truncated = false

  function add(path: Path, changeKind: ChangeKind, a: unknown, b: unknown) {
    if (changes.length >= MAX_CHANGES) {
      truncated = true
      return
    }
    changes.push({
      ...describePath(kind, path, before, after),
      kind: changeKind,
      before: changeKind === 'added' ? null : show(a),
      after: changeKind === 'removed' ? null : show(b),
    })
  }

  // a: önceki kopyadaki değer, b: bu kopyadaki. undefined = o tarafta hiç yok.
  function walk(path: Path, a: unknown, b: unknown) {
    if (isObject(a) && isObject(b)) {
      // Önce öncekinin alanları (değişti/silindi), sonra yalnızca yenide olanlar (eklendi).
      for (const key of Object.keys(a)) {
        if (IGNORED_FIELDS.has(key)) continue
        if (key in b) walk([...path, key], a[key], b[key])
        else add([...path, key], 'removed', a[key], undefined)
      }
      for (const key of Object.keys(b)) {
        if (!IGNORED_FIELDS.has(key) && !(key in a)) add([...path, key], 'added', undefined, b[key])
      }
    } else if (Array.isArray(a) && Array.isArray(b)) {
      for (let i = 0; i < Math.max(a.length, b.length); i++) {
        if (i >= b.length) add([...path, i], 'removed', a[i], undefined)
        else if (i >= a.length) add([...path, i], 'added', undefined, b[i])
        else walk([...path, i], a[i], b[i])
      }
    } else if (!sameValue(a, b)) {
      // null ↔ değer de buraya düşer: alan iki tarafta da var, değeri değişti.
      add(path, 'changed', a, b)
    }
  }

  walk([], before, after)
  return { changes, truncated }
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

// Nesne/dizi ile düz değer karşılaştırılıyorsa (tür değişmiş) metinleri farklıdır, "değişti" sayılır.
function sameValue(a: unknown, b: unknown): boolean {
  return JSON.stringify(a) === JSON.stringify(b)
}

function show(value: unknown): string {
  const text = value === undefined ? '' : JSON.stringify(value)
  return text.length <= MAX_VALUE_LENGTH ? text : `${text.slice(0, MAX_VALUE_LENGTH)}… (${text.length} karakter)`
}

// Yolun başı "nerede?" (area), kalanı "hangi alan?" (field). Ad bulmak için iki kopyaya da bakılır: silinen bir test
// yalnızca öncekinde, eklenen yalnızca yenide var.
function describePath(kind: RunKind, path: Path, before: RunSnapshot, after: RunSnapshot) {
  const [head, second, third] = path
  // path'in start'tan sonraki kısmı, okunur halde:
  // - Adı olan liste öğesi (ortam değişkeni, başlık, sorgu parametresi, çekilen değişken) sıra numarası yerine
  //   adıyla görünür: "Değişkenler › currency › Değer". Adı yoksa 1'den başlayan sırası: "Doğrulamalar › 2".
  // - Kullanıcının verdiği adlar (değişken, yol parametresi) çevrilmez: "path" adında bir değişken "Yol" olmasın.
  const fieldsFrom = (start: number) =>
    path
      .slice(start)
      .map((part, i) => {
        const at = start + i
        if (typeof part === 'number') {
          const item = valueAt(after, path.slice(0, at + 1)) ?? valueAt(before, path.slice(0, at + 1))
          return itemName(item) ?? String(part + 1)
        }
        const prev = path[at - 1]
        return typeof prev === 'string' && USER_KEYED.has(prev) ? part : (fieldLabels[part] ?? part)
      })
      .join(' › ')

  if (head === 'testCases' && second !== undefined) {
    const test = after.testCases[second] ?? before.testCases[second]
    return { area: `Test: ${test?.name ?? `#${second}`}`, field: fieldsFrom(2) }
  }
  if (head === 'environments' && second !== undefined) {
    const env = after.environments[second] ?? before.environments[second]
    return { area: env ? `Ortam: ${env.projectName} (${env.name})` : `Ortam #${second}`, field: fieldsFrom(2) }
  }
  if (head === 'definition') {
    const owner = kind === 'SUITE' ? 'Test seti' : 'Senaryo'
    if (second === 'steps' && typeof third === 'number') {
      return { area: `${owner}, ${third + 1}. adım`, field: fieldsFrom(3) }
    }
    return { area: owner, field: fieldsFrom(1) }
  }
  if (head === 'dataset') {
    if (second === 'rows' && typeof third === 'number') {
      // Satırın içindeki anahtar sütunun adıdır; olduğu gibi gösterilir.
      return { area: `Veri seti, ${third + 1}. satır`, field: path.slice(3).join(' › ') }
    }
    return { area: 'Veri seti', field: fieldsFrom(1) }
  }
  if (head === 'variables') {
    return { area: 'Başlangıç değişkenleri', field: fieldsFrom(1) }
  }
  return { area: 'Kopya', field: fieldsFrom(0) }
}

// Kopyanın içinde path'teki değer; yoksa undefined.
function valueAt(root: unknown, path: Path): unknown {
  let value: unknown = root
  for (const part of path) {
    if (Array.isArray(value) && typeof part === 'number') value = value[part]
    else if (isObject(value) && typeof part === 'string') value = value[part]
    else return undefined
  }
  return value
}

// Liste öğesinin adı: değişken, başlık, parametre ve atamada "name"; çekilen değişkende "variable".
function itemName(item: unknown): string | null {
  if (!isObject(item)) return null
  if (typeof item.name === 'string') return item.name
  if (typeof item.variable === 'string') return item.variable
  return null
}
