import { LogOut, Menu, Moon, ShieldCheck, Sun, UserRound } from 'lucide-react'
import { Link } from 'react-router'
import { useSession } from '../session/useSession'
import { useTheme } from './useTheme'

// Üst çubuk. Şablondaki topbar.hbs'nin sadeleştirilmiş hali: arama ve bildirim bizde olmadığı için çıkarıldı.
// Sağda tema düğmesi, giriş yapan kullanıcı (Hesabım sayfasına gider) ve çıkış.
export default function Topbar({ onMenuClick }: { onMenuClick: () => void }) {
  const { theme, toggleTheme } = useTheme()
  const { user, signOut } = useSession()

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
          <Link to="/account" className="btn btn-text-neutral inline-flex items-center gap-2" title="Hesabım">
            <UserRound size={18} /> <span className="max-w-40 truncate">{user.displayName}</span>
          </Link>
          {/* Çıkış isteği başarısız olursa (ör. backend kapalı) oturum zaten kullanılamaz; sayfayı yenilemek yeter. */}
          <button type="button" className="btn btn-circle btn-text-neutral" aria-label="Çıkış yap" title="Çıkış yap"
            onClick={() => void signOut().catch(() => window.location.reload())}>
            <LogOut size={18} />
          </button>
        </div>
      </div>
    </header>
  )
}
