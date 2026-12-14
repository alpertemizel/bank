import type { ReactNode } from 'react'

// Grafiklerin ortak parçaları: araç ipucu (tooltip), gösterge (legend) ve tablo görünümü.

export type TooltipRow = {
  color: string
  // Çizgi grafikte kısa çizgi, sütunda da kısa çizgi: ipucunda kutu yerine ince "çizgi anahtar".
  value: string
  label: string
}

type TooltipProps = {
  title: string
  rows: TooltipRow[]
  footer?: string
  // Grafiğin içindeki x konumu (piksel) ve grafiğin genişliği: ipucu kenardan taşmasın diye yönü seçilir.
  x: number
  width: number
}

// Değer önde ve kalın, seri adı arkada ve soluk: okuyucu seriyi zaten biliyor, sayıyı arıyor.
export function ChartTooltip({ title, rows, footer, x, width }: TooltipProps) {
  const onRight = x < width / 2
  return (
    <div
      className="pointer-events-none absolute top-2 z-10 min-w-40 rounded-md border border-subtle bg-(--viz-surface) px-3 py-2 text-sm shadow-md"
      style={onRight ? { left: x + 12 } : { right: width - x + 12 }}
      role="status"
    >
      <div className="mb-1 text-muted">{title}</div>
      {rows.map((row) => (
        <div key={row.label} className="flex items-center gap-2">
          <span className="inline-block h-0.5 w-3 rounded" style={{ background: row.color }} aria-hidden />
          <span className="font-semibold">{row.value}</span>
          <span className="text-muted">{row.label}</span>
        </div>
      ))}
      {footer && <div className="mt-1 text-muted">{footer}</div>}
    </div>
  )
}

export type LegendItem = {
  color: string
  label: string
  // Durum renklerinde renk tek başına anlam taşımasın: yanında simge.
  icon?: ReactNode
  // Göstergedeki işaret, grafikteki işareti taklit eder: sütun/alan için kutu, çizgi için çizgi.
  shape: 'rect' | 'line'
}

export function ChartLegend({ items }: { items: LegendItem[] }) {
  return (
    <ul className="mb-3 flex list-none flex-wrap gap-4 ps-0 text-sm text-muted">
      {items.map((item) => (
        <li key={item.label} className="flex items-center gap-1.5">
          {item.shape === 'rect' ? (
            <span className="inline-block size-2.5 rounded-sm" style={{ background: item.color }} aria-hidden />
          ) : (
            <span className="inline-block h-0.5 w-4 rounded" style={{ background: item.color }} aria-hidden />
          )}
          {item.icon}
          {item.label}
        </li>
      ))}
    </ul>
  )
}

// Her grafiğin verisi tablo olarak da okunabilsin: ekran okuyucu, renk ayırt edemeyen ya da ipucuna
// fareyle ulaşamayan kullanıcı için. <details>: tıklayınca açılan yerleşik HTML öğesi, JavaScript gerekmez.
export function ChartTable({ caption, headers, rows }: { caption: string; headers: string[]; rows: ReactNode[][] }) {
  return (
    <details className="mt-3 text-sm">
      <summary className="cursor-pointer text-muted">Tablo olarak göster</summary>
      <div className="mt-2 max-h-72 overflow-auto">
        <table className="table">
          <caption className="sr-only">{caption}</caption>
          <thead>
            <tr>
              {headers.map((h, i) => (
                <th key={h} scope="col" className={i === 0 ? 'ps-0' : 'text-end'}>{h}</th>
              ))}
            </tr>
          </thead>
          <tbody className="tabular-nums">
            {rows.map((cells, r) => (
              <tr key={r}>
                {cells.map((cell, i) => (
                  <td key={i} className={i === 0 ? 'ps-0' : 'text-end'}>{cell}</td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </details>
  )
}
