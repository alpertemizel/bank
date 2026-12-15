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
