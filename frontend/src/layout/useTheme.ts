import { useEffect, useState } from 'react'

// Açık/koyu tema durumu.
//
// Bu bir "custom hook": adı "use" ile başlayan, içinde useState/useEffect kullanan sıradan bir fonksiyon.
// Tema mantığını bileşenden ayırıp tek yerde topluyoruz; hangi bileşen isterse useTheme() diye çağırır.
//
// Kural (şablondakiyle aynı): kullanıcı bir seçim yapmadıysa işletim sisteminin teması geçerlidir;
// düğmeye basınca seçim localStorage'a ("theme" anahtarı) yazılır ve sonraki açılışlarda hatırlanır.
type Theme = 'light' | 'dark'

const darkQuery = window.matchMedia('(prefers-color-scheme: dark)')

function initialTheme(): Theme {
  const stored = localStorage.getItem('theme')
  if (stored === 'light' || stored === 'dark') return stored
  return darkQuery.matches ? 'dark' : 'light'
}

export function useTheme() {
  const [theme, setTheme] = useState<Theme>(initialTheme)

  // theme her değiştiğinde <html> etiketindeki "dark" sınıfını güncelle.
  useEffect(() => {
    document.documentElement.classList.toggle('dark', theme === 'dark')
  }, [theme])

  // Kullanıcı henüz seçim yapmadıysa işletim sistemi teması değişince onu takip et.
  useEffect(() => {
    function onSystemChange() {
      if (localStorage.getItem('theme') === null) {
        setTheme(darkQuery.matches ? 'dark' : 'light')
      }
    }
    darkQuery.addEventListener('change', onSystemChange)
    // useEffect'ten dönen fonksiyon "temizlik"tir: bileşen ekrandan kalkınca dinleyiciyi kaldırır.
    return () => darkQuery.removeEventListener('change', onSystemChange)
  }, [])

  function toggleTheme() {
    const next: Theme = theme === 'dark' ? 'light' : 'dark'
    localStorage.setItem('theme', next)
    setTheme(next)
  }

  return { theme, toggleTheme }
}
