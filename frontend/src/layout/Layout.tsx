import { useState } from 'react'
import { Outlet } from 'react-router'
import Sidebar from './Sidebar'
import Topbar from './Topbar'

// Her sayfanın ortak iskeleti: solda menü, üstte çubuk, ortada sayfa içeriği. Şablondaki layout.hbs'nin karşılığı.
//
// <Outlet />: React Router'ın "buraya o anki adrese ait sayfayı koy" yeri. App.tsx'te sayfalar
// bu Layout'un altına iç içe (nested route) tanımlı; Handlebars'taki {{> @partial-block}} ile aynı fikir.
export default function Layout() {
  // Mobil menü açık mı? Hem Topbar (açar) hem Sidebar (kapatır) kullandığı için state ortak ebeveynde, burada.
  const [menuOpen, setMenuOpen] = useState(false)

  return (
    <div className="lg:grid lg:grid-cols-[16rem_1fr]">
      <Sidebar open={menuOpen} onClose={() => setMenuOpen(false)} />
      {/* Mobilde menü açıkken arkadaki gri perde; tıklayınca menü kapanır. */}
      {menuOpen && <div className="offcanvas-backdrop lg:hidden" onClick={() => setMenuOpen(false)} />}

      <div className="flex min-h-dvh min-w-0 flex-col">
        <Topbar onMenuClick={() => setMenuOpen(true)} />
        <main className="p-4 sm:p-6 lg:p-8">
          <Outlet />
        </main>
        <footer className="mt-auto px-4 pb-6 text-sm text-muted sm:px-6 lg:px-8">
          Demir TestHub · Yalnızca sentetik test verisi kullanılır.
        </footer>
      </div>
    </div>
  )
}
