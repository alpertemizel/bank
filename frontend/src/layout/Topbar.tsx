import { Menu, Moon, ShieldCheck, Sun } from 'lucide-react'
import { useTheme } from './useTheme'

// Üst çubuk. Şablondaki topbar.hbs'nin sadeleştirilmiş hali: arama, bildirim ve kullanıcı menüsü
// henüz bizde olmadığı için çıkarıldı. Bunlar giriş (login) gibi özellikler gelince eklenir.
export default function Topbar({ onMenuClick }: { onMenuClick: () => void }) {
  const { theme, toggleTheme } = useTheme()

  return (
    <header className="sticky top-0 z-10 bg-muted dark:bg-default">
      <div className="flex h-(--topbar-height) items-center gap-3 px-4 sm:px-6 lg:px-8">
        <button type="button" className="btn btn-icon lg:hidden" onClick={onMenuClick} aria-label="Menüyü aç">
          <Menu size={20} />
        </button>

        {/* Hatırlatma: platform yalnızca test ortamlarına bağlanır (CLAUDE.md'deki kural). */}
        <span className="badge badge-subtle-success hidden items-center gap-1.5 sm:inline-flex">
          <ShieldCheck size={14} />
          Yalnızca DEV / TEST / UAT
        </span>

        <div className="ms-auto flex items-center gap-1">
          <button
            type="button"
            className="btn btn-circle btn-text-neutral"
            onClick={toggleTheme}
            aria-label={theme === 'dark' ? 'Açık temaya geç' : 'Koyu temaya geç'}
          >
            {theme === 'dark' ? <Sun size={20} /> : <Moon size={20} />}
          </button>
        </div>
      </div>
    </header>
  )
}
