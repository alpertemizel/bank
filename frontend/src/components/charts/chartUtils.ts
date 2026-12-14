import { useEffect, useRef, useState } from 'react'

// Grafiklerin ortak yardımcıları. Grafik kütüphanesi kullanmıyoruz: ihtiyacımız birkaç sütun ve çizgi,
// düz SVG ile yazmak hem öğretici hem de pakete yeni bağımlılık eklemiyor.

/**
 * Bir kutunun piksel genişliğini izler. SVG'nin genişliği ekran daralınca/genişleyince değişsin diye.
 * ResizeObserver: tarayıcının "bu elemanın boyutu değişti" haberini veren API'si.
 */
export function useElementWidth<T extends HTMLElement>() {
  const ref = useRef<T>(null)
  const [width, setWidth] = useState(0)
  useEffect(() => {
    const element = ref.current
    if (!element) return
    const observer = new ResizeObserver((entries) => setWidth(entries[0].contentRect.width))
    observer.observe(element)
    return () => observer.disconnect()
  }, [])
  return [ref, width] as const
}

/**
 * Eksen için "yuvarlak" en büyük değer ve ara çizgiler: 0..37 → 0, 10, 20, 30, 40.
 * Aralık 1, 2, 5 × 10^n değerlerinden seçilir; okuyan kişi 37 değil 40 gibi düz sayılar görür.
 */
export function niceTicks(max: number, targetCount = 4): number[] {
  if (max <= 0) return [0, 1]
  const rough = max / targetCount
  const power = 10 ** Math.floor(Math.log10(rough))
  const step = [1, 2, 5, 10].map((m) => m * power).find((s) => s >= rough) ?? 10 * power
  const ticks: number[] = []
  for (let value = 0; value < max + step; value += step) {
    ticks.push(value)
    if (value >= max) break
  }
  return ticks
}

/** Eksen sayısı: 10.000'in altında tam (1.500), üstünde kısa (12,9 B). Okuyan kişi "1,5 B ms" ile uğraşmasın. */
export function compactNumber(value: number): string {
  if (Math.abs(value) < 10_000) return value.toLocaleString('tr-TR')
  return new Intl.NumberFormat('tr-TR', { notation: 'compact', maximumFractionDigits: 1 }).format(value)
}

/** "2026-12-14" → "14 Ara". Tarih metni saat dilimine göre kaymasın diye parçalardan kurulur. */
export function shortDate(isoDate: string): string {
  const [y, m, d] = isoDate.split('-').map(Number)
  return new Date(y, m - 1, d).toLocaleDateString('tr-TR', { day: 'numeric', month: 'short' })
}

/** "2026-12-14" → "14 Aralık 2026 Pazartesi" (araç ipucu ve tablo için). */
export function longDate(isoDate: string): string {
  const [y, m, d] = isoDate.split('-').map(Number)
  return new Date(y, m - 1, d).toLocaleDateString('tr-TR', {
    day: 'numeric',
    month: 'long',
    year: 'numeric',
    weekday: 'long',
  })
}

export function percent(rate: number): string {
  return new Intl.NumberFormat('tr-TR', { style: 'percent', maximumFractionDigits: 1 }).format(rate)
}

/** X ekseninde en fazla ~7 tarih yazılsın: kaç noktada bir etiket? */
export function labelEvery(count: number, max = 7): number {
  return Math.max(1, Math.ceil(count / max))
}

/**
 * Üstü yuvarlak, tabanı düz dikdörtgen (sütunun "veri ucu" yuvarlak, taban çizgisine oturan ucu düz).
 * SVG path komutları: M = git, L = çizgi, Q = eğri (köşe yuvarlama), Z = kapat.
 */
export function roundedTopRect(x: number, y: number, width: number, height: number, radius: number): string {
  const r = Math.min(radius, width / 2, height)
  return [
    `M${x},${y + height}`,
    `L${x},${y + r}`,
    `Q${x},${y} ${x + r},${y}`,
    `L${x + width - r},${y}`,
    `Q${x + width},${y} ${x + width},${y + r}`,
    `L${x + width},${y + height}`,
    'Z',
  ].join(' ')
}
