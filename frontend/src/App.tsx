import { lazy } from 'react'
import { Navigate, Route, Routes } from 'react-router-dom'
import { ProtectedRoute } from './auth/ProtectedRoute'
import { AppShell } from './layout/AppShell'
import { DashboardPage } from './pages/DashboardPage'
import { LoginPage } from './pages/LoginPage'

// El login y el resumen viajan en el paquete inicial; las demás pantallas se descargan al visitarlas.
const HistoryPage = lazy(() => import('./pages/HistoryPage').then((module) => ({ default: module.HistoryPage })))
const OperationsPage = lazy(() => import('./pages/OperationsPage').then((module) => ({ default: module.OperationsPage })))
const PocketsPage = lazy(() => import('./pages/PocketsPage').then((module) => ({ default: module.PocketsPage })))
const ImportPage = lazy(() => import('./pages/ImportPage').then((module) => ({ default: module.ImportPage })))
const MarketDataPage = lazy(() => import('./pages/MarketDataPage').then((module) => ({ default: module.MarketDataPage })))
const ReportsPage = lazy(() => import('./pages/ReportsPage').then((module) => ({ default: module.ReportsPage })))
const SettingsPage = lazy(() => import('./pages/SettingsPage').then((module) => ({ default: module.SettingsPage })))

/** Define las rutas públicas y privadas que componen la aplicación. */
export function App() {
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
