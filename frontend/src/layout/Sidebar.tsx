import {
  CalendarClock,
  FolderKanban,
  History,
  LayoutDashboard,
  Layers,
  ListOrdered,
  ShieldCheck,
  Table,
  Users,
  X,
  type LucideIcon,
} from 'lucide-react'
import { NavLink, useLocation } from 'react-router'
import { useSession } from '../session/useSession'

// Sol menü. Şablondaki sidebar.hbs'nin React hali.
//
// Menü öğeleri bir dizi olarak tanımlı; JSX'te .map() ile çiziliyor (Handlebars'taki {{#each}} karşılığı).
// Yalnızca sayfası olan öğeler menüde; yeni bir ekran yazıldığında buraya bir satır eklenir.
// match: öğe hangi adreslerde seçili görünsün (verilmezse NavLink'in kendi kuralı: adres "to" ile başlıyorsa).
type NavItem = { name: string; icon: LucideIcon; to: string; match?: (pathname: string) => boolean }

// Menü, kullanıcının iş akışını sırasıyla izler: önce testleri tanımla, sonra çalıştır, sonra yönet.
// Her grubun bir başlığı (label) ve öğeleri (items) var; başlıksız ilk grup en üstte tek başına durur.
type NavGroup = { label?: string; items: NavItem[] }

const navGroups: NavGroup[] = [
  { items: [{ name: 'Dashboard', icon: LayoutDashboard, to: '/dashboard' }] },
  {
    label: 'Test tanımları',
    items: [
      // "/" her adresin başı olduğu için kendi kuralı var: ana sayfa ve API detayı (/projects/3).
      { name: "API'ler", icon: FolderKanban, to: '/', match: (p) => p === '/' || p.startsWith('/projects/') },
      { name: 'Senaryolar', icon: ListOrdered, to: '/scenarios' },
      { name: 'Veri setleri', icon: Table, to: '/datasets' },
      { name: 'Test setleri', icon: Layers, to: '/test-suites' },
    ],
  },
  {
    label: 'Çalıştırma',
    items: [
      { name: 'Zamanlama', icon: CalendarClock, to: '/schedules' },
      { name: 'Çalıştırma geçmişi', icon: History, to: '/runs' },
    ],
  },
]

const auditItem: NavItem = { name: 'Denetim kaydı', icon: ShieldCheck, to: '/audit' }
const usersItem: NavItem = { name: 'Kullanıcılar', icon: Users, to: '/users' }

type SidebarProps = {
  open: boolean // mobilde menü açık mı? (geniş ekranda menü hep görünür)
  onClose: () => void
}

export default function Sidebar({ open, onClose }: SidebarProps) {
  const { user, canAny } = useSession()
  // Yönetim grubu: kullanıcılar yalnızca sistem yöneticisine, denetim kaydı en az bir API'nin yöneticisine.
  const adminItems = [...(user.admin ? [usersItem] : []), ...(canAny('MANAGE') ? [auditItem] : [])]
  const groups = adminItems.length > 0 ? [...navGroups, { label: 'Yönetim', items: adminItems }] : navGroups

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
          {groups.map((group) => (
            // key: React'in listedeki öğeleri ayırt etmesi için benzersiz bir değer.
            <div key={group.label ?? 'main'} className={group.label ? 'mt-5' : undefined}>
              {/* Grup başlığı tıklanmaz; yalnızca altındaki öğelerin ne işe yaradığını söyler. */}
              {group.label && (
                <div className="mb-1 px-4 text-xs font-semibold tracking-wide text-muted uppercase">{group.label}</div>
              )}
              <NavList items={group.items} onNavigate={onClose} />
            </div>
          ))}
        </nav>
      </div>
    </aside>
  )
}

function NavList({ items, onNavigate }: { items: NavItem[]; onNavigate: () => void }) {
  const { pathname } = useLocation()
  return (
    <div className="list-group gap-1 bg-transparent">
      {items.map(({ name, icon: Icon, to, match }) => (
        // NavLink: Link'in, "şu an bu adresteyim" bilgisini bilen hali. className'e fonksiyon verirsek
        // isActive değerine göre farklı sınıf döndürebiliriz. Öğenin kendi "match" kuralı varsa o geçerli.
        <NavLink
          key={name}
          to={to}
          onClick={onNavigate}
          className={({ isActive }) =>
            `list-group-item list-group-item-action flex items-center gap-3 rounded-lg border-0 py-2.5 text-sm ${
              (match ? match(pathname) : isActive) ? 'active font-medium hover:bg-primary-lighter' : 'text-muted'
            }`
          }
        >
          <Icon size={18} />
          {name}
        </NavLink>
      ))}
    </div>
  )
}

function Logo() {
  return (
    <NavLink to="/" className="flex items-center gap-2 text-xl font-bold text-default no-underline">
      {/* public/ klasöründeki dosyalar sitenin kökünden sunulur: public/logo.svg → /logo.svg */}
      <img src="/logo.svg" alt="" className="size-9" />
      Demir TestHub
    </NavLink>
  )
}
