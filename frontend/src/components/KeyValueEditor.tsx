import { Plus, X } from 'lucide-react'
import type { NameValue } from '../api/explorer'

type Props = {
  rows: NameValue[]
  onChange: (rows: NameValue[]) => void
  namePlaceholder: string
  valuePlaceholder: string
}

// Ad-değer satırlarını düzenleyen küçük tablo: query parametreleri ve başlıklar için ortak.
//
// "Kontrollü bileşen" (controlled component): satırları kendisi tutmaz; üst bileşenden "rows" olarak alır,
// her değişiklikte yeni listeyi onChange ile geri verir. Böylece verinin tek sahibi üst bileşendir.
export default function KeyValueEditor({ rows, onChange, namePlaceholder, valuePlaceholder }: Props) {
  // React'te state'i yerinde değiştirmeyiz (rows[i].name = ...); değişmiş YENİ bir liste üretiriz.
  // React yalnızca yeni bir nesne gördüğünde ekranı yeniden çizer.
  function update(index: number, field: keyof NameValue, value: string) {
    onChange(rows.map((row, i) => (i === index ? { ...row, [field]: value } : row)))
  }

  return (
    <div className="flex flex-col gap-2">
      {rows.map((row, index) => (
        // key olarak index kullanmak, satırlar yalnızca sondan eklenip silindiğinde sorun çıkarmaz.
        <div key={index} className="flex gap-2">
          <input
            className="form-control form-control-sm w-1/3 font-mono"
            value={row.name}
            onChange={(e) => update(index, 'name', e.target.value)}
            placeholder={namePlaceholder}
            aria-label={namePlaceholder}
          />
          <input
            className="form-control form-control-sm flex-1 font-mono"
            value={row.value}
            onChange={(e) => update(index, 'value', e.target.value)}
            placeholder={valuePlaceholder}
            aria-label={valuePlaceholder}
          />
          <button
            type="button"
            className="btn btn-text-danger btn-sm"
            onClick={() => onChange(rows.filter((_, i) => i !== index))}
            aria-label="Satırı sil"
          >
            <X size={16} />
          </button>
        </div>
      ))}
      <div>
        <button
          type="button"
          className="btn btn-text-primary btn-sm inline-flex items-center gap-1"
          onClick={() => onChange([...rows, { name: '', value: '' }])}
        >
          <Plus size={16} /> Ekle
        </button>
      </div>
    </div>
  )
}
