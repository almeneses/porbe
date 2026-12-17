import { lazy, useEffect } from 'react'
import type { ComponentType } from 'react'
import { Navigate, Route, Routes } from 'react-router-dom'
import { ProtectedRoute } from './auth/ProtectedRoute'
import { AppShell } from './layout/AppShell'
import { DashboardPage } from './pages/DashboardPage'
import { LoginPage } from './pages/LoginPage'

const preloaders: Array<() => Promise<unknown>> = []

/**
 * El login y el resumen viajan en el paquete inicial; las demás pantallas van en chunks propios que se
 * precargan tras el primer render. Como el router navega dentro de una transición, la pantalla anterior
 * sigue visible hasta que la nueva está lista.
 */
function lazyPage<K extends string>(load: () => Promise<Record<K, ComponentType>>, name: K) {
  preloaders.push(load)
  return lazy(() => load().then((module) => ({ default: module[name] })))
}

const HistoryPage = lazyPage(() => import('./pages/HistoryPage'), 'HistoryPage')
const OperationsPage = lazyPage(() => import('./pages/OperationsPage'), 'OperationsPage')
const PocketsPage = lazyPage(() => import('./pages/PocketsPage'), 'PocketsPage')
const ImportPage = lazyPage(() => import('./pages/ImportPage'), 'ImportPage')
const MarketDataPage = lazyPage(() => import('./pages/MarketDataPage'), 'MarketDataPage')
const ReportsPage = lazyPage(() => import('./pages/ReportsPage'), 'ReportsPage')
const SettingsPage = lazyPage(() => import('./pages/SettingsPage'), 'SettingsPage')

/** Define las rutas públicas y privadas que componen la aplicación. */
export function App() {
  useEffect(() => preloaders.forEach((load) => void load()), [])
  return (
    <Routes>
      <Route path="/iniciar-sesion" element={<LoginPage />} />
      <Route element={<ProtectedRoute />}>
        <Route element={<AppShell />}>
          <Route index element={<Navigate to="/resumen" replace />} />
          <Route path="/resumen" element={<DashboardPage />} />
          <Route path="/historico" element={<HistoryPage />} />
          <Route path="/operaciones" element={<OperationsPage />} />
          <Route path="/bolsillos" element={<PocketsPage />} />
          <Route path="/importar" element={<ImportPage />} />
          <Route path="/mercado" element={<MarketDataPage />} />
          <Route path="/informes" element={<ReportsPage />} />
          <Route path="/configuracion" element={<SettingsPage />} />
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/resumen" replace />} />
    </Routes>
  )
}
