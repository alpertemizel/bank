import { CheckCircle2, XCircle } from 'lucide-react'
import { useState, type KeyboardEvent } from 'react'
import type { DayPoint } from '../../api/dashboard'
import { ChartLegend, ChartTable, ChartTooltip } from './ChartParts'
import {
  compactNumber,
  labelEvery,
  longDate,
  niceTicks,
  percent,
  roundedTopRect,
  shortDate,
  useElementWidth,
} from './chartUtils'

const HEIGHT = 220
const MARGIN = { top: 12, right: 8, bottom: 24, left: 36 }
const MAX_BAR = 24 // sütun en fazla 24px kalın; kalan boşluk "nefes payı"
const GAP = 2 // üst üste binen iki parça arasında 2px zemin rengi boşluk

// Günlük çalıştırmalar: her gün bir sütun, alt parça "kaldı", üst parça "geçti".
// Kalanlar tabanda: asıl merak edilen o, ortak taban çizgisinde günler arası karşılaştırılabilir.
export default function DailyRunsChart({ daily }: { daily: DayPoint[] }) {
  const [ref, width] = useElementWidth<HTMLDivElement>()
  const [active, setActive] = useState<number | null>(null)

  const plotWidth = Math.max(0, width - MARGIN.left - MARGIN.right)
  const plotHeight = HEIGHT - MARGIN.top - MARGIN.bottom
  const max = Math.max(...daily.map((d) => d.passed + d.failed), 0)
  const ticks = niceTicks(max)
  const top = ticks[ticks.length - 1]
  const band = daily.length > 0 ? plotWidth / daily.length : 0
  const barWidth = Math.max(2, Math.min(MAX_BAR, band * 0.7))
  // Etiket başına ~56px: dar ekranda daha seyrek tarih yazılır, etiketler birbirine değmez.
  const every = labelEvery(daily.length, Math.max(2, Math.min(7, Math.floor(plotWidth / 56))))
  const y = (value: number) => MARGIN.top + plotHeight - (value / top) * plotHeight

  // Klavye: grafiğe Tab ile gelinip ← → ile günler arasında dolaşılır; ipucu fareyle aynı bilgiyi verir.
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
  const activeX = active !== null ? MARGIN.left + band * active + band / 2 : 0

  return (
    <div>
      <ChartLegend
        items={[
          { color: 'var(--viz-good)', label: 'Geçti', shape: 'rect', icon: <CheckCircle2 size={14} aria-hidden /> },
          { color: 'var(--viz-critical)', label: 'Kaldı', shape: 'rect', icon: <XCircle size={14} aria-hidden /> },
        ]}
      />
      <div ref={ref} className="relative">
        {width > 0 && (
          <svg
            width={width}
            height={HEIGHT}
            tabIndex={0}
            role="group"
            aria-label="Günlük çalıştırmalar. Günler arasında ok tuşlarıyla gezinin."
            onKeyDown={handleKey}
            onBlur={() => setActive(null)}
            onPointerLeave={() => setActive(null)}
            className="outline-none focus-visible:ring-2 focus-visible:ring-primary"
          >
            {/* Yatay ızgara: ince, düz, geri planda */}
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

            {daily.map((day, i) => {
              const x = MARGIN.left + band * i + (band - barWidth) / 2
              const failedTop = y(day.failed)
              const total = day.passed + day.failed
              // Parçalar: tabanda "kaldı", üstünde 2px boşluk, sonra "geçti". En üstteki parçanın ucu yuvarlak.
              const failedHeight = y(0) - failedTop
              const passedBottom = day.failed > 0 ? failedTop - GAP : y(0)
              const passedHeight = Math.max(0, passedBottom - y(total))
              return (
                <g key={day.date} opacity={active === null || active === i ? 1 : 0.55}>
                  {day.failed > 0 && (
                    day.passed > 0 ? (
                      <rect x={x} y={failedTop} width={barWidth} height={failedHeight} fill="var(--viz-critical)" />
                    ) : (
                      <path d={roundedTopRect(x, failedTop, barWidth, failedHeight, 4)} fill="var(--viz-critical)" />
                    )
                  )}
                  {day.passed > 0 && passedHeight > 0 && (
                    <path d={roundedTopRect(x, y(total), barWidth, passedHeight, 4)} fill="var(--viz-good)" />
                  )}
                  {i % every === 0 && (
                    <text x={MARGIN.left + band * i + band / 2} y={HEIGHT - 6} textAnchor="middle" fontSize={11}
                      fill="var(--viz-text-secondary)">
                      {shortDate(day.date)}
                    </text>
                  )}
                  {/* Görünmez isabet alanı: sütunun tüm yüksekliği ve genişliği; ince sütuna nişan almak gerekmez. */}
                  <rect x={MARGIN.left + band * i} y={MARGIN.top} width={band} height={plotHeight}
                    fill="transparent" onPointerEnter={() => setActive(i)} />
                </g>
              )
            })}
          </svg>
        )}
        {activeDay && (
          <ChartTooltip
            x={activeX}
            width={width}
            title={longDate(activeDay.date)}
            rows={[
              { color: 'var(--viz-good)', value: String(activeDay.passed), label: 'geçti' },
              { color: 'var(--viz-critical)', value: String(activeDay.failed), label: 'kaldı' },
            ]}
            footer={
              activeDay.passed + activeDay.failed > 0
                ? `Başarı oranı ${percent(activeDay.passed / (activeDay.passed + activeDay.failed))}`
                : 'Çalıştırma yok'
            }
          />
        )}
      </div>
      <ChartTable
        caption="Günlük çalıştırmalar"
        headers={['Gün', 'Geçti', 'Kaldı', 'Başarı oranı']}
        rows={daily.map((d) => [
          longDate(d.date),
          d.passed,
          d.failed,
          d.passed + d.failed > 0 ? percent(d.passed / (d.passed + d.failed)) : '—',
        ])}
      />
    </div>
  )
}
