import { useState, type KeyboardEvent, type PointerEvent } from 'react'
import type { DayPoint } from '../../api/dashboard'
import { ChartLegend, ChartTable, ChartTooltip } from './ChartParts'
import { compactNumber, labelEvery, longDate, niceTicks, shortDate, useElementWidth } from './chartUtils'

const HEIGHT = 220
const MARGIN = { top: 12, right: 12, bottom: 24, left: 44 }

type SeriesKey = 'avgResponseMs' | 'p95ResponseMs'

// Seri sırası ve rengi sabit: ortalama hep 1. renk (mavi), p95 hep 2. renk (turuncu).
const SERIES: { key: SeriesKey; label: string; color: string }[] = [
  { key: 'avgResponseMs', label: 'Ortalama', color: 'var(--viz-series-1)' },
  { key: 'p95ResponseMs', label: 'p95', color: 'var(--viz-series-2)' },
]

function ms(value: number | null): string {
  return value === null ? '—' : `${value.toLocaleString('tr-TR')} ms`
}

/**
 * Çizginin SVG yolu. Değeri olmayan günde (o gün hiç istek yok) çizgi kopar: "M" ile yeni parça başlar.
 * Boşluğu 0 ile doldurmak "o gün API çok hızlıydı" gibi yanlış bir şey söylerdi.
 */
function linePath(values: (number | null)[], x: (i: number) => number, y: (v: number) => number): string {
  let path = ''
  let drawing = false
  values.forEach((value, i) => {
    if (value === null) {
      drawing = false
      return
    }
    path += `${drawing ? 'L' : 'M'}${x(i)},${y(value)} `
    drawing = true
  })
  return path
}

// Hedef API'lerin günlük yanıt süresi: ortalama ve p95 (isteklerin %95'i bu sürenin altında).
// İkisi de milisaniye: tek eksen yeterli (iki farklı ölçekli eksen asla kullanılmaz).
export default function ResponseTimeChart({ daily }: { daily: DayPoint[] }) {
  const [ref, width] = useElementWidth<HTMLDivElement>()
  const [active, setActive] = useState<number | null>(null)

  const plotWidth = Math.max(0, width - MARGIN.left - MARGIN.right)
  const plotHeight = HEIGHT - MARGIN.top - MARGIN.bottom
  const values = daily.flatMap((d) => [d.avgResponseMs, d.p95ResponseMs]).filter((v): v is number => v !== null)
  const ticks = niceTicks(Math.max(...values, 0))
  const top = ticks[ticks.length - 1]
  // Tek gün varsa ortaya koy; birden fazlaysa ilk gün sol kenarda, son gün sağ kenarda.
  const x = (i: number) => MARGIN.left + (daily.length > 1 ? (plotWidth * i) / (daily.length - 1) : plotWidth / 2)
  const y = (v: number) => MARGIN.top + plotHeight - (v / top) * plotHeight
  // Etiket başına ~56px: dar ekranda daha seyrek tarih yazılır, etiketler birbirine değmez.
  const every = labelEvery(daily.length, Math.max(2, Math.min(7, Math.floor(plotWidth / 56))))

  // Artı imleci (crosshair): fare hangi güne en yakınsa ona oturur; 2px çizgiye nişan almak gerekmez.
  function handlePointer(event: PointerEvent<SVGSVGElement>) {
    const left = event.currentTarget.getBoundingClientRect().left
    const relative = event.clientX - left - MARGIN.left
    const index = daily.length > 1 ? Math.round((relative / plotWidth) * (daily.length - 1)) : 0
    setActive(Math.min(daily.length - 1, Math.max(0, index)))
  }

  function handleKey(event: KeyboardEvent) {
    if (event.key === 'ArrowRight' || event.key === 'ArrowLeft') {
      event.preventDefault()
      const step = event.key === 'ArrowRight' ? 1 : -1
      setActive((current) => Math.min(daily.length - 1, Math.max(0, (current ?? daily.length - 1) + step)))
    } else if (event.key === 'Escape') {
      setActive(null)
    }
  }

  const activeDay = active !== null ? daily[active] : null

  return (
    <div>
      <ChartLegend items={SERIES.map((s) => ({ color: s.color, label: s.label, shape: 'line' as const }))} />
      <div ref={ref} className="relative">
        {width > 0 && (
          <svg
            width={width}
            height={HEIGHT}
            tabIndex={0}
            role="group"
            aria-label="Günlük yanıt süreleri. Günler arasında ok tuşlarıyla gezinin."
            onKeyDown={handleKey}
            onPointerMove={handlePointer}
            onPointerLeave={() => setActive(null)}
            onBlur={() => setActive(null)}
            className="outline-none focus-visible:ring-2 focus-visible:ring-primary"
          >
            {ticks.map((tick) => (
              <g key={tick}>
                <line x1={MARGIN.left} x2={width - MARGIN.right} y1={y(tick)} y2={y(tick)}
                  stroke={tick === 0 ? 'var(--viz-axis)' : 'var(--viz-grid)'} strokeWidth={1} />
                <text x={MARGIN.left - 6} y={y(tick)} dy="0.32em" textAnchor="end" fontSize={11}
                  fill="var(--viz-text-secondary)" className="tabular-nums">
                  {compactNumber(tick)}
                </text>
              </g>
            ))}
            {daily.map((day, i) =>
              // Son gün her zaman etiketli (en çok bakılan gün o).
              i % every === 0 || i === daily.length - 1 ? (
                // İlk ve son etiket kenara yaslanır: ortalansaydı yarısı çizim alanının dışına taşıp kırpılırdı.
                <text key={day.date} x={x(i)} y={HEIGHT - 6} textAnchor={i === 0 && daily.length > 1 ? 'start' : i === daily.length - 1 && daily.length > 1 ? 'end' : 'middle'} fontSize={11}
                  fill="var(--viz-text-secondary)">
                  {shortDate(day.date)}
                </text>
              ) : null,
            )}

            {activeDay && (
              <line x1={x(active!)} x2={x(active!)} y1={MARGIN.top} y2={MARGIN.top + plotHeight}
                stroke="var(--viz-axis)" strokeWidth={1} />
            )}

            {SERIES.map((s) => (
              <path key={s.key} d={linePath(daily.map((d) => d[s.key]), x, y)} fill="none" stroke={s.color}
                strokeWidth={2} strokeLinejoin="round" strokeLinecap="round" />
            ))}

            {/* Tek başına kalan günler (önü ve arkası boş) çizgi olarak görünmez; nokta olarak çizilir. */}
            {SERIES.map((s) =>
              daily.map((d, i) => {
                const value = d[s.key]
                const isolated = value !== null && (daily[i - 1]?.[s.key] ?? null) === null
                  && (daily[i + 1]?.[s.key] ?? null) === null
                return isolated ? (
                  <circle key={`${s.key}-${d.date}`} cx={x(i)} cy={y(value)} r={3} fill={s.color} />
                ) : null
              }),
            )}

            {/* Etkin gündeki noktalar: 8px, çevresinde 2px zemin rengi halka (çizgilerin üstünde okunsun). */}
            {activeDay &&
              SERIES.map((s) => {
                const value = activeDay[s.key]
                return value === null ? null : (
                  <circle key={s.key} cx={x(active!)} cy={y(value)} r={4} fill={s.color}
                    stroke="var(--viz-surface)" strokeWidth={2} />
                )
              })}
          </svg>
        )}
        {activeDay && (
          <ChartTooltip
            x={x(active!)}
            width={width}
            title={longDate(activeDay.date)}
            rows={SERIES.map((s) => ({ color: s.color, value: ms(activeDay[s.key]), label: s.label }))}
            footer={activeDay.avgResponseMs === null ? 'Bu gün istek yok' : undefined}
          />
        )}
      </div>
      <ChartTable
        caption="Günlük yanıt süreleri"
        headers={['Gün', 'Ortalama', 'p95']}
        rows={daily.map((d) => [longDate(d.date), ms(d.avgResponseMs), ms(d.p95ResponseMs)])}
      />
    </div>
  )
}
