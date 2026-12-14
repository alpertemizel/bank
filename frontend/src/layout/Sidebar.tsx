import {
  ChartColumn,
  FlaskConical,
  FolderKanban,
  ListChecks,
  Play,
  Settings,
  ShieldCheck,
  X,
  type LucideIcon,
} from 'lucide-react'
import { NavLink } from 'react-router'

// Sol menü. Şablondaki sidebar.hbs'nin React hali.
//
// Menü öğeleri bir dizi olarak tanımlı; JSX'te .map() ile çiziliyor (Handlebars'taki {{#each}} karşılığı).
// "to" alanı olmayan öğeler henüz yazılmamış ekranlar: tıklanamaz, soluk görünür.
type NavItem = { name: string; icon: LucideIcon; to?: string }

const mainNav: NavItem[] = [
  { name: 'Projeler', icon: FolderKanban, to: '/' },
  { name: 'Test senaryoları', icon: ListChecks },
  { name: 'Koşumlar', icon: Play },
  { name: 'Raporlar', icon: ChartColumn },
  { name: 'Denetim kaydı', icon: ShieldCheck, to: '/audit' },
]

const bottomNav: NavItem[] = [{ name: 'Ayarlar', icon: Settings }]

type SidebarProps = {
  open: boolean // mobilde menü açık mı? (geniş ekranda menü hep görünür)
  onClose: () => void
}

export default function Sidebar({ open, onClose }: SidebarProps) {
  return (
    <aside
      // offcanvas-lg: geniş ekranda (lg) normal bir sütun, dar ekranda soldan kayan panel.
      // "show" sınıfı paneli dar ekranda görünür yapar; onu open değerine göre biz ekliyoruz.
      className={`offcanvas-lg offcanvas-start w-64 border-subtle bg-subtle lg:sticky lg:top-0 lg:h-dvh lg:border-e ${open ? 'show' : ''}`}
      aria-label="Ana menü"
    >
      <div className="flex h-full flex-col">
        <div className="flex h-(--topbar-height) shrink-0 items-center justify-between px-6">
          <Logo />
          <button type="button" className="btn btn-icon -me-3 lg:hidden" onClick={onClose} aria-label="Menüyü kapat">
            <X size={20} />
          </button>
        </div>

        <nav className="flex grow flex-col overflow-y-auto px-4 pb-6">
          <NavList items={mainNav} onNavigate={onClose} />
          <hr className="my-4 border-subtle" />
          <NavList items={bottomNav} onNavigate={onClose} />
        </nav>
      </div>
    </aside>
  )
}

function NavList({ items, onNavigate }: { items: NavItem[]; onNavigate: () => void }) {
  return (
    <div className="list-group gap-1 bg-transparent">
      {items.map(({ name, icon: Icon, to }) =>
        to ? (
          // NavLink: Link'in, "şu an bu adresteyim" bilgisini bilen hali. className'e fonksiyon verirsek
          // isActive değerine göre farklı sınıf döndürebiliriz. "/" her adresin başı olduğu için
          // proje detayındayken (/projects/3) de "Projeler" seçili görünür; burada istediğimiz de bu.
          <NavLink
            key={name}
            to={to}
            onClick={onNavigate}
            className={({ isActive }) =>
              `list-group-item list-group-item-action flex items-center gap-3 rounded-lg border-0 py-2.5 text-sm ${
                isActive ? 'active font-medium hover:bg-primary-lighter' : 'text-muted'
              }`
            }
          >
            <Icon size={18} />
            {name}
          </NavLink>
        ) : (
          <span
            key={name}
            className="list-group-item disabled flex items-center gap-3 rounded-lg border-0 py-2.5 text-sm"
            aria-disabled="true"
            title="Yakında"
          >
            <Icon size={18} />
            {name}
          </span>
        ),
      )}
    </div>
  )
}

function Logo() {
  return (
    <NavLink to="/" className="flex items-center gap-2 text-xl font-bold text-default no-underline">
      <span className="flex size-9 items-center justify-center rounded-lg bg-primary text-white">
        <FlaskConical size={20} />
      </span>
      Demir TestHub
    </NavLink>
  )
}
