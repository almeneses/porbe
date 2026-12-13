/* eslint-disable react-refresh/only-export-components */
import { createContext, useContext, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { apiRequest, apiSend } from '../auth/api'
import { AppLoader } from '../components/AppLoader'
import { useTranslation } from 'react-i18next'

const ACTIVE_PORTFOLIO_KEY = 'porbe.activePortfolioId'

export interface PortfolioDefinition {
  id: number
  name: string
  baseCurrency: string
  scheduledReportEnabled: boolean
  createdAt: string
  updatedAt: string
}

interface PortfolioContextValue {
  portfolios: PortfolioDefinition[]
  activePortfolio: PortfolioDefinition
  selectPortfolio: (id: number) => void
  createPortfolio: (name: string) => Promise<PortfolioDefinition>
  renamePortfolio: (id: number, name: string) => Promise<PortfolioDefinition>
  updateScheduledReport: (id: number, enabled: boolean) => Promise<PortfolioDefinition>
}

const PortfolioContext = createContext<PortfolioContextValue | null>(null)

/** Mantiene una única selección de portafolio compartida por todas las pantallas privadas. */
export function PortfolioProvider({ children }: { children: ReactNode }) {
  const { t } = useTranslation()
  const [portfolios, setPortfolios] = useState<PortfolioDefinition[]>([])
  const [activeId, setActiveId] = useState<number | null>(null)
  const [error, setError] = useState(false)

  useEffect(() => {
    let active = true
    apiRequest<PortfolioDefinition[]>('/api/portfolios')
      .then((items) => {
        if (!active || items.length === 0) return
        const storedId = Number(window.localStorage.getItem(ACTIVE_PORTFOLIO_KEY))
        const selected = items.find((item) => item.id === storedId) ?? items[0]
        setPortfolios(items)
        setActiveId(selected.id)
      })
      .catch(() => { if (active) setError(true) })
    return () => { active = false }
  }, [])

  const activePortfolio = portfolios.find((portfolio) => portfolio.id === activeId) ?? null

  const value = useMemo<PortfolioContextValue | null>(() => {
    if (!activePortfolio) return null
    const activate = (id: number) => {
      window.localStorage.setItem(ACTIVE_PORTFOLIO_KEY, String(id))
      setActiveId(id)
    }
    /** Reemplaza en la lista el portafolio que devolvió el backend tras modificarlo. */
    const replace = (id: number, updated: PortfolioDefinition) => {
      setPortfolios((current) => current.map((portfolio) => portfolio.id === id ? updated : portfolio))
      return updated
    }
    const selectPortfolio = (id: number) => {
      if (portfolios.some((portfolio) => portfolio.id === id)) activate(id)
    }
    const createPortfolio = async (name: string) => {
      const created = await apiSend<PortfolioDefinition>('POST', '/api/portfolios', { name })
      setPortfolios((current) => [...current, created])
      activate(created.id)
      return created
    }
    const renamePortfolio = async (id: number, name: string) => replace(id, await apiSend<PortfolioDefinition>('PUT', `/api/portfolios/${id}`, { name }))
    const updateScheduledReport = async (id: number, enabled: boolean) =>
      replace(id, await apiSend<PortfolioDefinition>('PUT', `/api/portfolios/${id}/scheduled-report?enabled=${enabled}`))
    return { portfolios, activePortfolio, selectPortfolio, createPortfolio, renamePortfolio, updateScheduledReport }
  }, [activePortfolio, portfolios])

  if (error) return <div className="page-state page-state--error"><strong>{t('portfolio.loadError')}</strong></div>
  if (!value) return <AppLoader />
  return <PortfolioContext.Provider value={value}>{children}</PortfolioContext.Provider>
}

/** Expone el portafolio activo y las acciones sobre la lista de portafolios. */
export function usePortfolio() {
  const context = useContext(PortfolioContext)
  if (!context) throw new Error('usePortfolio debe usarse dentro de PortfolioProvider.')
  return context
}
