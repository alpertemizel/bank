// Backend'deki /api/datasets uç noktalarıyla konuşan fonksiyonlar.
// Veri seti: senaryoyu satır satır çalıştırmak için girdi tablosu. Her satır bir iterasyon; satırdaki değerler
// adımlarda {{data.sutunAdi}} olarak kullanılır. Senaryolar gibi projeye bağlı değildir.
import { request } from './client'

// Bir satır: sütun adı → değer. Değerler hep metin; boş hücre "".
export type DatasetRow = Record<string, string>

// Sütun türü: değer JSON gövdeye "{{data.x}}" (tırnak içinde, tek başına) yazılınca nasıl gider.
// TEXT → "1000" (metin), NUMBER → 1000 (sayı), BOOLEAN → true. Boş hücre Sayı ve Doğru/Yanlış sütununda null olur.
export type ColumnType = 'TEXT' | 'NUMBER' | 'BOOLEAN'

export const columnTypeLabels: Record<ColumnType, string> = { TEXT: 'Metin', NUMBER: 'Sayı', BOOLEAN: 'Doğru/Yanlış' }

// Listede bir veri seti: satırların kendisi değil, sayısı gelir.
export type DatasetSummary = {
  id: number
  name: string
  description: string | null
  columns: string[]
  columnTypes: Record<string, ColumnType>
  rowCount: number
  // Bu veri setini kullanan senaryoların adları; doluysa silinemez.
  usedBy: string[]
  updatedAt: string
}

// Bir veri setinin tamamı (düzenleyici için).
export type Dataset = {
  id: number
  name: string
  description: string | null
  columns: string[]
  columnTypes: Record<string, ColumnType>
  rows: DatasetRow[]
  usedBy: string[]
  createdAt: string
  updatedAt: string
}

// Başka bir kaydın (senaryo, çalıştırma sonucu) içinde kısa başvuru.
export type DatasetRef = {
  id: number
  name: string
  columns: string[]
  rowCount: number
}

export type DatasetRequest = {
  name: string
  description: string | null
  columns: string[]
  rows: DatasetRow[]
  // Verilmeyen sütun Metin.
  columnTypes: Record<string, ColumnType>
}

// İçe aktarma önizlemesinin sonucu: dosyadan okunan tablo (henüz kaydedilmedi).
export type DatasetContent = {
  columns: string[]
  // JSON dosyasında değerlerden çıkarılır (sayı → Sayı); CSV'de hepsi Metin.
  columnTypes: Record<string, ColumnType>
  rows: DatasetRow[]
}

export type DatasetFormat = 'CSV' | 'JSON'

const BASE = '/api/datasets'

export function listDatasets(): Promise<DatasetSummary[]> {
  return request<DatasetSummary[]>(BASE)
}

export function getDataset(id: number): Promise<Dataset> {
  return request<Dataset>(`${BASE}/${id}`)
}

export function createDataset(body: DatasetRequest): Promise<Dataset> {
  return request<Dataset>(BASE, { method: 'POST', body: JSON.stringify(body) })
}

export function updateDataset(id: number, body: DatasetRequest): Promise<Dataset> {
  return request<Dataset>(`${BASE}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteDataset(id: number): Promise<void> {
  return request<void>(`${BASE}/${id}`, { method: 'DELETE' })
}

// Dosyanın metnini backend'e gönderip tabloya çevirtir; KAYDETMEZ. Kurallar (sütun adları, satır sınırı)
// kaydetmedekiyle aynı, hatalı dosya burada satır numarasıyla reddedilir.
export function parseDataset(format: DatasetFormat, content: string): Promise<DatasetContent> {
  return request<DatasetContent>(`${BASE}/parse`, { method: 'POST', body: JSON.stringify({ format, content }) })
}
