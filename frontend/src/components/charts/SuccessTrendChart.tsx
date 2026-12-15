import { useState } from 'react'
import type { DayPoint } from '../../api/dashboard'
import { ChartTable, ChartTooltip } from './ChartParts'
import { labelEvery, longDate, percent, shortDate, useElementWidth } from './chartUtils'

const HEIGHT = 180
const MARGIN = { top: 12, right: 12, bottom: 24, left: 40 }
const TICKS = [0, 0.25, 0.5, 0.75, 1]

// Günlük başarı oranı: o gün çalışanların yüzde kaçı geçti. Tek çizgi; çalıştırma olmayan günlerde çizgi
// kesilir (o gün %0 değil, "veri yok"). Grafik kütüphanesi yok: düz SVG.
export default function SuccessTrendChart({ daily }: { daily: DayPoint[] }) {
  const [ref, width] = useElementWidth<HTMLDivElement>()
  const [hover, setHover] = useState<number | null>(null)

  const rates = daily.map((d) => (d.passed + d.failed === 0 ? null : d.passed / (d.passed + d.failed)))
  const innerWidth = Math.max(0, width - MARGIN.left - MARGIN.right)
  const innerHeight = HEIGHT - MARGIN.top - MARGIN.bottom
  const step = daily.length > 1 ? innerWidth / (daily.length - 1) : 0
  const x = (i: number) => MARGIN.left + i * step
  const y = (rate: number) => MARGIN.top + (1 - rate) * innerHeight

  // Veri olan ardışık günler tek parça çizgi olur; boş gün çizgiyi böler.
  const segments: { i: number; rate: number }[][] = []
  rates.forEach((rate, i) => {
    if (rate === null) return
    const last = segments.at(-1)
    if (last && last.at(-1)!.i === i - 1) last.push({ i, rate })
    else segments.push([{ i, rate }])
  })
  const every = labelEvery(daily.length)

  if (rates.every((r) => r === null)) {
    return <p className="mb-0 text-muted">Bu dönemde çalıştırma yok; trend ilk çalıştırmadan sonra görünür.</p>
  }

  return (
    <div>
      <div ref={ref} className="relative" onMouseLeave={() => setHover(null)}>
        {width > 0 && (
          <svg width={width} height={HEIGHT} role="img" aria-label="Günlük başarı oranı grafiği">
            {TICKS.map((t) => (
              <g key={t}>
                <line x1={MARGIN.left} x2={width - MARGIN.right} y1={y(t)} y2={y(t)} stroke="var(--viz-grid)" />
                <text x={MARGIN.left - 6} y={y(t)} dy="0.32em" textAnchor="end" fontSize={11} fill="var(--viz-text-secondary)">
                  {percent(t)}
                </text>
              </g>
            ))}
            {daily.map((d, i) => i % every === 0 && (
              <text key={d.date} x={x(i)} y={HEIGHT - 6} textAnchor="middle" fontSize={11} fill="var(--viz-text-secondary)">
                {shortDate(d.date)}
              </text>
            ))}
            {segments.map((seg) => (
              <polyline key={seg[0].i} fill="none" stroke="var(--viz-series-1)" strokeWidth={2}
                strokeLinejoin="round" strokeLinecap="round"
                points={seg.map((p) => `${x(p.i)},${y(p.rate)}`).join(' ')} />
            ))}
            {segments.flat().map((p) => (
              <circle key={p.i} cx={x(p.i)} cy={y(p.rate)} r={hover === p.i ? 4.5 : 2.5}
                fill="var(--viz-surface)" stroke="var(--viz-series-1)" strokeWidth={2} />
            ))}
            {/* Görünmez geniş şeritler: fareyle günün üstüne gelmek kolay olsun. */}
            {daily.map((d, i) => (
              <rect key={d.date} x={x(i) - step / 2} y={MARGIN.top} width={Math.max(step, 8)} height={innerHeight}
                fill="transparent" onMouseEnter={() => setHover(i)} />
            ))}
          </svg>
        )}
        {hover !== null && (
          <ChartTooltip
            title={longDate(daily[hover].date)}
            x={x(hover)}
            width={width}
            rows={[{
              color: 'var(--viz-series-1)',
              value: rates[hover] === null ? '—' : percent(rates[hover]!),
              label: 'başarı',
            }]}
            footer={`${daily[hover].passed} geçti · ${daily[hover].failed} kaldı`}
          />
        )}
      </div>
      <ChartTable
        caption="Günlük başarı oranı"
        headers={['Gün', 'Başarı', 'Geçti', 'Kaldı']}
        rows={daily.map((d, i) => [longDate(d.date), rates[i] === null ? '—' : percent(rates[i]!), d.passed, d.failed])}
      />
    </div>
  )
}
