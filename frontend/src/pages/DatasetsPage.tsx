import { Plus, Upload, X } from 'lucide-react'
import { useEffect, useRef, useState, type ChangeEvent, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import {
  createDataset,
  deleteDataset,
  getDataset,
  listDatasets,
  parseDataset,
  updateDataset,
  columnTypeLabels,
  type ColumnType,
  type DatasetSummary,
} from '../api/datasets'
import { isSecretName } from '../components/runVariables'
import { useSession } from '../session/useSession'

// "/datasets": veri setleri. Senaryoyu farklı girdilerle tekrar tekrar çalıştırmak için tablo: her satır bir
// iterasyon, satırdaki değerler adımlarda {{data.sutunAdi}} olarak kullanılır. Örnek: aynı transfer senaryosu
// "geçerli tutar", "sıfır tutar", "yetersiz bakiye" satırlarıyla ayrı ayrı çalışır.
//
// Düzenleyici tabloyu iki parça tutar: sütun adları (columns) ve hücreler (cells, satır × sütun). Hücreleri
// sütun adına göre değil SIRAYA göre tutuyoruz; böylece sütunun adı değişince değerleri kaybolmaz.
// Kaydederken backend'in beklediği {sütun: değer} nesnelerine çevrilir.
//
// Her sütunun bir TÜRÜ var (Metin / Sayı / Doğru-Yanlış): JSON gövdede "{{data.amount}}" yazılınca Sayı sütunun değeri
// tırnaksız (1000), Metin sütununki tırnaklı ("1000") gider. Türler de sütunlar gibi sırayla tutulur (types).

const NAME_PATTERN = /^[A-Za-z_][A-Za-z0-9_]{0,63}$/
const MAX_ROWS = 1000
const MAX_COLUMNS = 50
// Bir sayfada gösterilen satır sayısı: 1000 satırın hepsi aynı anda çizilse her tuş vuruşu yavaşlardı.
const PAGE_SIZE = 100
// JSON'un sayı yazımı (backend TypedValue.isJsonNumber ile aynı): -12, 0, 10.50, 1e5. "007" ve "10,50" sayı değil.
const JSON_NUMBER = /^-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?$/

// Hücre değeri sütunun türüne uyuyor mu? Boş hücre her türde serbest (Sayı/Doğru-Yanlış sütununda null gider).
function cellFits(value: string, type: ColumnType): boolean {
  if (value === '' || type === 'TEXT') return true
  if (type === 'NUMBER') return JSON_NUMBER.test(value)
  return /^(true|false)$/i.test(value)
}

// Türüne uymayan hücreler; ilk birkaçı gösterilir (1000 satırda hepsini listelemek okunmazdı).
function cellProblems(columns: string[], types: ColumnType[], cells: string[][]): string[] {
  const problems: string[] = []
  cells.forEach((row, r) =>
    row.forEach((value, c) => {
      if (!cellFits(value, types[c] ?? 'TEXT')) {
        problems.push(
          types[c] === 'NUMBER'
            ? `${r + 1}. satır, "${columns[c]}": "${value}" sayı değil (ondalık ayırıcı nokta: 10.50; binlik ayırıcı yok).`
            : `${r + 1}. satır, "${columns[c]}": true ya da false olmalı.`,
        )
      }
    }),
  )
  return problems.length > 5 ? [...problems.slice(0, 5), `… ve ${problems.length - 5} hücre daha.`] : problems
}

// Sütun adlarındaki sorunlar; backend de aynı kurallarla reddeder, burada önceden gösteriyoruz.
function columnProblems(columns: string[]): string[] {
  const problems: string[] = []
  const seen = new Set<string>()
  columns.forEach((raw, i) => {
    const name = raw.trim()
    if (name === '') problems.push(`${i + 1}. sütunun adı boş.`)
    else if (!NAME_PATTERN.test(name))
      problems.push(`"${name}": harf ya da _ ile başlamalı; yalnızca İngilizce harf, rakam ve _ (boşluk, Türkçe karakter olmaz).`)
    else if (isSecretName(name)) problems.push(`"${name}": sır gibi görünen ad kullanılamaz (veri setleri düz metin saklanır).`)
    else if (seen.has(name.toLowerCase())) problems.push(`"${name}" iki kez var.`)
    seen.add(name.toLowerCase())
  })
  return problems
}

export default function DatasetsPage() {
  // Veri setleri ortak. Bir API'de editör olmak yeter; başka API'lerin senaryolarında kullanılan seti backend korur.
  const canEdit = useSession().canAny('EDIT')
  const [datasets, setDatasets] = useState<DatasetSummary[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  // Düzenleyici
  const [formOpen, setFormOpen] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [columns, setColumns] = useState<string[]>([])
  const [types, setTypes] = useState<ColumnType[]>([])
  const [cells, setCells] = useState<string[][]>([])
  const [page, setPage] = useState(0)
  const [saving, setSaving] = useState(false)
  const [importing, setImporting] = useState(false)
  // Gizli <input type="file">'a erişmek için. useRef: çizimler arasında aynı kalan bir "kutu"; DOM öğesini tutar.
  const fileInput = useRef<HTMLInputElement>(null)

  const problems = [...columnProblems(columns), ...cellProblems(columns, types, cells)]
  const pageCount = Math.max(1, Math.ceil(cells.length / PAGE_SIZE))
  const pageStart = page * PAGE_SIZE

  useEffect(() => {
    listDatasets()
      .then(setDatasets)
      .catch((e) => setError(errorMessage(e)))
      .finally(() => setLoading(false))
  }, [])

  async function refresh() {
    setDatasets(await listDatasets())
  }

  function openNew() {
    setEditingId(null)
    setName('')
    setDescription('')
    // Boş tablo yerine örnek bir başlangıç: kullanıcı neyi doldurduğunu hemen görsün.
    setColumns(['amount', 'currency'])
    setTypes(['NUMBER', 'TEXT'])
    setCells([['', '']])
    setPage(0)
    setFormOpen(true)
    setError(null)
  }

  async function startEdit(summary: DatasetSummary) {
    try {
      const dataset = await getDataset(summary.id)
      setEditingId(dataset.id)
      setName(dataset.name)
      setDescription(dataset.description ?? '')
      setColumns(dataset.columns)
      setTypes(dataset.columns.map((c) => dataset.columnTypes[c] ?? 'TEXT'))
      setCells(dataset.rows.map((row) => dataset.columns.map((c) => row[c] ?? '')))
      setPage(0)
      setFormOpen(true)
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  function closeForm() {
    setFormOpen(false)
    setEditingId(null)
  }

  // --- Tablo düzenleme: her işlem yeni bir dizi üretir (state yerinde değiştirilmez, bkz. KeyValueEditor) ---

  function renameColumn(index: number, value: string) {
    setColumns(columns.map((c, i) => (i === index ? value : c)))
  }

  function addColumn() {
    setColumns([...columns, ''])
    setTypes([...types, 'TEXT'])
    setCells(cells.map((row) => [...row, '']))
  }

  function removeColumn(index: number) {
    setColumns(columns.filter((_, i) => i !== index))
    setTypes(types.filter((_, i) => i !== index))
    setCells(cells.map((row) => row.filter((_, i) => i !== index)))
  }

  function setCell(rowIndex: number, columnIndex: number, value: string) {
    setCells(cells.map((row, r) => (r === rowIndex ? row.map((v, c) => (c === columnIndex ? value : v)) : row)))
  }

  function addRow() {
    const next = [...cells, columns.map(() => '')]
    setCells(next)
    // Yeni satır son sayfada; oraya geç ki kullanıcı eklediğini görsün.
    setPage(Math.floor((next.length - 1) / PAGE_SIZE))
  }

  function removeRow(index: number) {
    const next = cells.filter((_, i) => i !== index)
    setCells(next)
    setPage((p) => Math.min(p, Math.max(0, Math.ceil(next.length / PAGE_SIZE) - 1)))
  }

  // Dosya seçilince: metnini oku, backend'e tabloya çevirt, düzenleyiciye koy. Kaydetmez; kullanıcı görüp kaydeder.
  async function handleFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    // Aynı dosya yeniden seçilebilsin diye input'u sıfırla (değer değişmezse onChange tetiklenmez).
    event.target.value = ''
    if (!file) return
    const hasData = cells.some((row) => row.some((v) => v.trim() !== ''))
    if (hasData && !confirm('Tablodaki mevcut sütun ve satırlar dosyadakilerle değiştirilsin mi?')) return
    setImporting(true)
    try {
      const format = file.name.toLowerCase().endsWith('.json') ? 'JSON' : 'CSV'
      // file.text(): dosyanın içeriğini metin olarak okur (UTF-8). Okuma tarayıcıda olur, dosya hiçbir yere yüklenmez;
      // backend'e yalnızca metni gider.
      const content = await parseDataset(format, await file.text())
      setColumns(content.columns)
      setTypes(content.columns.map((c) => content.columnTypes[c] ?? 'TEXT'))
      setCells(content.rows.map((row) => content.columns.map((c) => row[c] ?? '')))
      setPage(0)
      if (name.trim() === '') setName(file.name.replace(/\.[^.]+$/, ''))
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setImporting(false)
    }
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      const names = columns.map((c) => c.trim())
      const body = {
        name,
        description: description.trim() === '' ? null : description,
        columns: names,
        // Satır dizisini {sütun: değer} nesnelerine çevir: ["1000", "KGS"] → {amount: "1000", currency: "KGS"}.
        rows: cells.map((row) => Object.fromEntries(names.map((c, i) => [c, row[i] ?? '']))),
        columnTypes: Object.fromEntries(names.map((c, i) => [c, types[i] ?? 'TEXT'])),
      }
      if (editingId === null) {
        await createDataset(body)
      } else {
        await updateDataset(editingId, body)
      }
      closeForm()
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  async function handleDelete(dataset: DatasetSummary) {
    if (!confirm(`"${dataset.name}" veri seti silinsin mi?`)) return
    try {
      await deleteDataset(dataset.id)
      if (editingId === dataset.id) closeForm()
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <>
      <h1 className="mb-1 text-2xl font-bold">Veri setleri</h1>
      <p className="text-muted">
        Bir senaryoyu farklı girdilerle tekrar tekrar çalıştırmak için tablo. Senaryoya bağlanan veri setinin her
        satırı bir <strong>iterasyon</strong> olur; satırdaki değerler adımlarda <code>{'{{data.sutunAdi}}'}</code>{' '}
        ile kullanılır.
      </p>

      {error && (
        <div className="alert alert-subtle-danger mt-4" role="alert">{error}</div>
      )}

      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="card-title text-lg">Tüm veri setleri</h2>
            {!formOpen && canEdit && (
              <button className="btn btn-outline-primary btn-sm inline-flex items-center gap-1" onClick={openNew}>
                <Plus size={14} /> Yeni veri seti
              </button>
            )}
          </div>

          {formOpen && (
            <form onSubmit={handleSubmit} className="mb-6 rounded-md border border-subtle p-4">
              <div className="mb-4 grid gap-4 sm:grid-cols-2">
                <div className="form-field">
                  <label htmlFor="datasetName" className="form-label">Veri seti adı</label>
                  <input
                    id="datasetName"
                    className="form-control"
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    placeholder="Transfer verileri"
                    maxLength={200}
                    required
                  />
                </div>
                <div className="form-field">
                  <label htmlFor="datasetDescription" className="form-label">Açıklama</label>
                  <input
                    id="datasetDescription"
                    className="form-control"
                    value={description}
                    onChange={(e) => setDescription(e.target.value)}
                    maxLength={2000}
                  />
                </div>
              </div>

              <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
                <span className="form-label mb-0">
                  Tablo <span className="text-sm font-normal text-muted">· {cells.length} satır · {columns.length} sütun</span>
                </span>
                <div className="flex items-center gap-2">
                  <input ref={fileInput} type="file" accept=".csv,.json,.txt,text/csv,application/json" hidden
                    onChange={(e) => void handleFile(e)} />
                  <button type="button" className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1"
                    onClick={() => fileInput.current?.click()} disabled={importing}>
                    <Upload size={14} /> {importing ? 'Okunuyor…' : 'CSV/JSON içe aktar'}
                  </button>
                </div>
              </div>
              <p className="mb-3 text-sm text-muted">
                CSV'de ilk satır sütun adlarıdır; ayraç virgül, noktalı virgül ya da sekme olabilir (Excel'in "CSV UTF-8"
                kaydı uygundur). JSON'da nesne dizisi beklenir: <code>{'[{"amount": 1000, "currency": "KGS"}]'}</code>.
              </p>

              <div className="mb-2 overflow-x-auto rounded-md border border-subtle">
                <table className="table mb-0 text-sm">
                  <thead>
                    <tr>
                      <th scope="col" className="w-10 text-muted">#</th>
                      {columns.map((column, c) => (
                        <th scope="col" key={c} className="min-w-36">
                          <div className="flex items-center gap-1">
                            <input
                              className="form-control form-control-sm font-mono"
                              value={column}
                              onChange={(e) => renameColumn(c, e.target.value)}
                              placeholder="sutunAdi"
                              aria-label={`${c + 1}. sütunun adı`}
                            />
                            <button type="button" className="btn btn-icon btn-sm" onClick={() => removeColumn(c)}
                              disabled={columns.length === 1} aria-label={`${column || c + 1} sütununu sil`}>
                              <X size={14} />
                            </button>
                          </div>
                          <select
                            className="form-select form-select-sm mt-1 font-normal"
                            value={types[c] ?? 'TEXT'}
                            onChange={(e) => setTypes(types.map((t, i) => (i === c ? (e.target.value as ColumnType) : t)))}
                            aria-label={`${column || c + 1} sütununun türü`}
                          >
                            {Object.entries(columnTypeLabels).map(([value, label]) => (
                              <option key={value} value={value}>{label}</option>
                            ))}
                          </select>
                        </th>
                      ))}
                      <th scope="col" className="w-10">
                        <button type="button" className="btn btn-icon btn-sm" onClick={addColumn}
                          disabled={columns.length >= MAX_COLUMNS} aria-label="Sütun ekle" title="Sütun ekle">
                          <Plus size={14} />
                        </button>
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {cells.slice(pageStart, pageStart + PAGE_SIZE).map((row, offset) => {
                      const r = pageStart + offset
                      return (
                        <tr key={r}>
                          <td className="text-muted tabular-nums">{r + 1}</td>
                          {row.map((value, c) => (
                            <td key={c}>
                              <input
                                className={`form-control form-control-sm font-mono ${cellFits(value, types[c] ?? 'TEXT') ? '' : 'is-invalid'}`}
                                value={value}
                                onChange={(e) => setCell(r, c, e.target.value)}
                                aria-label={`${r + 1}. satır, ${columns[c] || `${c + 1}. sütun`}`}
                              />
                            </td>
                          ))}
                          <td>
                            <button type="button" className="btn btn-icon btn-sm" onClick={() => removeRow(r)}
                              aria-label={`${r + 1}. satırı sil`}>
                              <X size={14} />
                            </button>
                          </td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
              </div>

              <div className="mb-4 flex flex-wrap items-center gap-3">
                <button type="button" className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
                  onClick={addRow} disabled={cells.length >= MAX_ROWS}>
                  <Plus size={14} /> Satır ekle
                </button>
                {pageCount > 1 && (
                  <span className="ms-auto flex items-center gap-2 text-sm text-muted">
                    <button type="button" className="btn btn-outline-neutral btn-sm" onClick={() => setPage(page - 1)}
                      disabled={page === 0}>Önceki</button>
                    {pageStart + 1}–{Math.min(pageStart + PAGE_SIZE, cells.length)} / {cells.length}
                    <button type="button" className="btn btn-outline-neutral btn-sm" onClick={() => setPage(page + 1)}
                      disabled={page >= pageCount - 1}>Sonraki</button>
                  </span>
                )}
              </div>

              {problems.length > 0 ? (
                <ul className="mb-4 text-sm text-danger">
                  {problems.map((p) => <li key={p}>{p}</li>)}
                </ul>
              ) : (
                columns.length > 0 && (
                  <p className="mb-4 text-sm text-muted">
                    Adımlarda kullanım:{' '}
                    {columns.map((c) => (
                      <code key={c} className="me-2">{`{{data.${c.trim()}}}`}</code>
                    ))}
                  </p>
                )
              )}

              <div className="flex gap-2">
                <button type="submit" className="btn btn-primary" disabled={saving || problems.length > 0 || columns.length === 0}>
                  {saving ? 'Kaydediliyor…' : editingId === null ? 'Veri setini kaydet' : 'Kaydet'}
                </button>
                <button type="button" className="btn btn-outline-neutral" onClick={closeForm}>Vazgeç</button>
              </div>
            </form>
          )}

          {datasets.length === 0 ? (
            !formOpen && (
              <p className="mb-0 text-muted">
                {loading ? 'Yükleniyor…' : 'Henüz veri seti yok. Tablo oluşturmak ya da CSV/JSON içe aktarmak için "Yeni veri seti"ne basın.'}
              </p>
            )
          ) : (
            <div className="overflow-x-auto">
              <table className="table">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Ad</th>
                    <th scope="col">Sütunlar</th>
                    <th scope="col" className="text-end">Satır</th>
                    <th scope="col">Kullanan senaryolar</th>
                    <th scope="col"></th>
                  </tr>
                </thead>
                <tbody>
                  {datasets.map((dataset) => (
                    <tr key={dataset.id} className={dataset.id === editingId ? 'table-active' : undefined}>
                      <td className="ps-0">
                        <div className="font-semibold">{dataset.name}</div>
                        {dataset.description && <div className="text-sm text-muted">{dataset.description}</div>}
                      </td>
                      <td className="text-sm">
                        <div className="flex flex-wrap gap-1">
                          {/* Metin dışındaki türler adın yanında: "amount · Sayı". */}
                          {dataset.columns.map((c) => {
                            const type = dataset.columnTypes[c] ?? 'TEXT'
                            return (
                              <code key={c}>{type === 'TEXT' ? c : `${c} · ${columnTypeLabels[type]}`}</code>
                            )
                          })}
                        </div>
                      </td>
                      <td className="text-end tabular-nums">{dataset.rowCount}</td>
                      <td className="text-sm text-muted">
                        {dataset.usedBy.length === 0 ? '—' : dataset.usedBy.join(', ')}
                      </td>
                      <td className="pe-0 text-end whitespace-nowrap">{canEdit && <>
                        <button className="btn btn-text-primary btn-sm" onClick={() => void startEdit(dataset)}>
                          Düzenle
                        </button>
                        <button
                          className="btn btn-text-danger btn-sm"
                          onClick={() => void handleDelete(dataset)}
                          disabled={dataset.usedBy.length > 0}
                          title={dataset.usedBy.length > 0 ? 'Senaryolarda kullanılıyor; önce senaryolardan kaldırın.' : undefined}
                        >
                          Sil
                        </button>
                      </>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>
    </>
  )
}
