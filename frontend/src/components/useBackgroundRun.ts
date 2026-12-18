import { useEffect, useRef, useState } from 'react'
import { cancelRun, waitForRun, type RunDetail, type RunProgress, type RunStarted } from '../api/runs'

// Arka planda çalıştırmanın ekran tarafı (Faz 6a): başlat → ilerlemeyi izle → bitince sonucu ver; arada "İptal".
//
// Kullanım (senaryolar ve test setleri sayfası):
//   const background = useBackgroundRun()
//   const detail = await background.run(scenario.id, () => startScenario(...))
//   background.live?.targetId === scenario.id  → o satır çalışıyor, background.live.progress ilerlemesi
//   background.cancel()                        → iptal iste
//
// Aynı anda tek çalıştırma izlenir (sayfadaki düğmeler bir çalıştırma sürerken kapalı).

// Şu an izlenen çalıştırma.
export type LiveRun = {
  runId: number
  // Hangi satırın (senaryo/test seti) çalıştığı.
  targetId: number
  progress: RunProgress | null
  cancelRequested: boolean
}

export function useBackgroundRun() {
  const [live, setLive] = useState<LiveRun | null>(null)
  // Sayfa kapanınca (bileşen ekrandan kalkınca) durumu sormayı bırakmak için. Çalıştırma sunucuda sürer; sonucu
  // geçmişte görünür.
  const abort = useRef<AbortController | null>(null)

  useEffect(() => () => abort.current?.abort(), [])

  async function run(targetId: number, start: () => Promise<RunStarted>): Promise<RunDetail> {
    const started = await start()
    const controller = new AbortController()
    abort.current = controller
    setLive({ runId: started.runId, targetId, progress: null, cancelRequested: false })
    try {
      return await waitForRun(
        started.runId,
        (summary) =>
          setLive((prev) =>
            prev && prev.runId === started.runId
              ? { ...prev, progress: summary.progress, cancelRequested: prev.cancelRequested || !!summary.progress?.cancelRequested }
              : prev,
          ),
        controller.signal,
      )
    } finally {
      setLive(null)
    }
  }

  async function cancel(): Promise<void> {
    if (!live) return
    // Düğme hemen "İptal ediliyor…" olsun; sunucunun yanıtını beklemeden.
    setLive((prev) => (prev ? { ...prev, cancelRequested: true } : prev))
    await cancelRun(live.runId)
  }

  return { live, run, cancel }
}

// "Çalışıyor… 3/7 adım" metni. İlerleme henüz gelmediyse yalnızca "Çalışıyor…".
export function progressText(live: LiveRun): string {
  if (live.cancelRequested) return 'İptal ediliyor…'
  const p = live.progress
  return p ? `Çalışıyor… ${p.done}/${p.total} ${p.unit}` : 'Çalışıyor…'
}
