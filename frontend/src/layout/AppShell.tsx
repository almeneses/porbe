import { ChartNoAxesCombined, Clock3, FileImage, FileSpreadsheet, History, LayoutDashboard, LogOut, PiggyBank, Settings } from 'lucide-react'
import { Suspense, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { NavLink, Outlet } from 'react-router-dom'
import { useAuth } from '../auth/AuthProvider'
import { Logo } from '../components/Logo'
import { ThemeToggle } from '../components/ThemeToggle'
import { PortfolioSwitcher } from '../components/PortfolioSwitcher'
import { LoadingState } from '../components/ui'

/** Navegación principal compartida por escritorio y móvil. */
const navigation = [
  { to: '/resumen', label: 'nav.summary', icon: LayoutDashboard },
  { to: '/historico', label: 'nav.history', icon: History },
  { to: '/operaciones', label: 'nav.operations', icon: Clock3 },
  { to: '/bolsillos', label: 'nav.pockets', icon: PiggyBank },
  { to: '/importar', label: 'nav.import', icon: FileSpreadsheet },
  { to: '/mercado', label: 'nav.market', icon: ChartNoAxesCombined },
  { to: '/informes', label: 'nav.reports', icon: FileImage },
  { to: '/configuracion', label: 'nav.settings', icon: Settings },
]

const mobileNavigation = ['/resumen', '/historico', '/informes', '/operaciones']
  .map((to) => navigation.find((item) => item.to === to))
  .filter((item): item is (typeof navigation)[number] => item != null)

/** Distribuye el menú lateral, la navegación móvil y el contenido autenticado. */
export function AppShell() {
  const { t } = useTranslation()
  const { user, logout } = useAuth()
  const [loggingOut, setLoggingOut] = useState(false)

  async function handleLogout() {
    setLoggingOut(true)
    try {
      await logout()
    } finally {
      setLoggingOut(false)
    }
  }

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="sidebar__top">
          <Logo />
          <PortfolioSwitcher />
          <nav className="sidebar__nav" aria-label="Navegación principal">
            <NavItems items={navigation} className="nav-item" iconSize={19} />
          </nav>
        </div>
        <div className="sidebar__account">
          <span className="avatar">{user?.username.slice(0, 1).toUpperCase()}</span>
          <div className="sidebar__identity">
            <strong>{user?.username}</strong>
            <span>Administrador</span>
          </div>
          <button className="icon-button" onClick={handleLogout} disabled={loggingOut} aria-label={t('nav.logout')} title={t('nav.logout')}>
            <LogOut size={18} />
          </button>
        </div>
      </aside>

      <div className="app-content">
        <header className="mobile-header">
          <Logo />
          <PortfolioSwitcher compact />
          <ThemeToggle />
        </header>
        <main className="page-content">
          <div className="desktop-theme"><ThemeToggle /></div>
          <Suspense fallback={<LoadingState label={t('app.loading')} />}><Outlet /></Suspense>
        </main>
        <nav className="bottom-nav" aria-label="Navegación móvil">
          <NavItems items={mobileNavigation} className="bottom-nav__item" iconSize={20} />
        </nav>
      </div>
    </div>
  )
}

/** Enlaces de navegación con la variante activa de la clase BEM recibida. */
function NavItems({ items, className, iconSize }: { items: typeof navigation; className: string; iconSize: number }) {
  const { t } = useTranslation()
  return items.map(({ to, label, icon: Icon }) => (
    <NavLink key={to} to={to} className={({ isActive }) => `${className}${isActive ? ` ${className}--active` : ''}`}>
      <Icon size={iconSize} />
      <span>{t(label)}</span>
    </NavLink>
  ))
}
