import { CheckCircle2, MinusCircle, XCircle } from 'lucide-react'
import type { ReactNode } from 'react'
import type { TestStatus } from '../../api/dashboard'
import { percent } from './chartUtils'

type Part = { label: string; value: number; color: string; textColor: string; icon: ReactNode }

// Testlerin durumu: tek bir bütünün (tüm testler) parçalara bölünüşü, bir bakışta. Bu yüzden pasta/halka
// değil "kalın bölümlü çubuk": her parça kendi bloğu, payı üzerinde yazılı, adları altta gösterge olarak.
export default function TestStatusBar({ tests }: { tests: TestStatus }) {
  const parts: Part[] = [
    { label: 'Geçiyor', value: tests.passing, color: 'var(--viz-good)', textColor: '#ffffff',
      icon: <CheckCircle2 size={14} aria-hidden /> },
    { label: 'Kalıyor', value: tests.failing, color: 'var(--viz-critical)', textColor: '#ffffff',
      icon: <XCircle size={14} aria-hidden /> },
    { label: 'Dönemde çalışmadı', value: tests.notRun, color: 'var(--viz-neutral)', textColor: 'var(--viz-neutral-ink)',
      icon: <MinusCircle size={14} aria-hidden /> },
  ]
  const visible = parts.filter((p) => p.value > 0)

  if (tests.total === 0) {
    return <p className="mb-0 text-muted">Henüz test yok.</p>
  }

  const summary = parts.map((p) => `${p.label}: ${p.value}`).join(', ')
  return (
    <div>
      {/* Bloklar arasında 2px boşluk (gap-0.5); her blok genişliği payıyla orantılı. Sıfır olan parça çizilmez. */}
      <div className="flex h-7 gap-0.5" role="img" aria-label={`Toplam ${tests.total} test. ${summary}`}>
        {visible.map((p) => {
          const share = p.value / tests.total
          return (
            <div
              key={p.label}
              className="flex items-center overflow-visible rounded px-2 text-xs font-semibold"
              style={{ flexGrow: p.value, flexBasis: 0, background: p.color, color: p.textColor }}
              title={`${p.label}: ${p.value} (${percent(share)})`}
            >
              {/* Pay yalnızca sığarsa yazılır (dar blokta kırpılmış metin göstermektense hiç göstermeyiz). */}
              {share >= 0.12 && <span className="whitespace-nowrap">{percent(share)}</span>}
            </div>
          )
        })}
      </div>
      <ul className="mt-3 flex list-none flex-wrap gap-4 ps-0 text-sm">
        {parts.map((p) => (
          <li key={p.label} className="flex items-center gap-1.5">
            <span className="inline-block size-2.5 rounded-sm" style={{ background: p.color }} aria-hidden />
            <span className="text-muted">{p.icon}</span>
            <span className="text-muted">{p.label}</span>
            <span className="font-semibold">{p.value}</span>
          </li>
        ))}
      </ul>
    </div>
  )
}
