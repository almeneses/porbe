import { apiRequest, apiSend } from '../auth/api'

/** Estado consolidado de precios para un activo del portafolio. */
export interface MarketTickerStatus {
  ticker: string
  name: string | null
  currency: string | null
  exchange: string | null
  sector: string
  firstOperationDate: string
  lastPriceDate: string | null
  lastClose: number | null
  provisional: boolean
  storedDays: number
  lastSyncedAt: string | null
  hasIcon: boolean
  iconUpdatedAt: string | null
  source: string
}

/** Cobertura completa disponible en la fuente de mercado configurada. */
export interface MarketDataStatus {
  source: string
  checkedAt: string
  tickers: MarketTickerStatus[]
}

/** Resultado individual de una sincronización de precios. */
export interface TickerSyncResult {
  ticker: string
  success: boolean
  storedPrices: number
  message: string
}

/** Resumen agregado de la sincronización solicitada por el usuario. */
export interface MarketDataSyncResult {
  totalTickers: number
  successfulTickers: number
  storedPrices: number
  message: string
  results: TickerSyncResult[]
}

export type WeekDay = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY'

/** Programación semanal persistida en el backend. */
export interface MarketDataSchedule {
  enabled: boolean
  dayOfWeek: WeekDay
  runTime: string
  timezone: string
  nextRunAt: string | null
  lastRunAt: string | null
  lastRunStatus: 'RUNNING' | 'SUCCESS' | 'PARTIAL' | 'FAILED' | null
  lastRunMessage: string | null
  updatedBy: string
  updatedAt: string
}

export interface MarketWeeklyClosePoint {
  weekEnding: string
  closePrice: number | null
  priceDate: string | null
  provisional: boolean
}

export interface MarketTickerWeeklyCloses {
  ticker: string
  name: string | null
  currency: string | null
  sector: string
  closes: MarketWeeklyClosePoint[]
}

/** Cierres de todos los viernes desde el 19 de enero de 2024. */
export interface MarketWeeklyCloses {
  calculatedAt: string
  from: string
  to: string
  tickerCount: number
  weekCount: number
  complete: boolean
  tickers: MarketTickerWeeklyCloses[]
}

const tickerPath = (ticker: string) => `/api/market-data/${encodeURIComponent(ticker)}`

/** Cliente de los endpoints de consulta y sincronización de mercado. */
export const marketDataApi = {
  status: (portfolioId: number) => apiRequest<MarketDataStatus>(`/api/market-data?portfolioId=${portfolioId}`),
  sync: (portfolioId: number) => apiSend<MarketDataSyncResult>('POST', `/api/market-data/sync?portfolioId=${portfolioId}`),
  weeklyCloses: (portfolioId: number) => apiRequest<MarketWeeklyCloses>(`/api/market-data/weekly-closes?portfolioId=${portfolioId}`),
  schedule: () => apiRequest<MarketDataSchedule>('/api/market-data/schedule'),
  updateSchedule: (schedule: Pick<MarketDataSchedule, 'enabled' | 'dayOfWeek' | 'runTime'>) =>
    apiSend<MarketDataSchedule>('PUT', '/api/market-data/schedule', schedule),
  updateSector: (ticker: string, sector: string) => apiSend<{ ticker: string; sector: string }>('PUT', `${tickerPath(ticker)}/sector`, { sector }),
  updateIcon: (ticker: string, file: File) => {
    const formData = new FormData()
    formData.append('file', file)
    return apiSend<{ ticker: string; hasIcon: boolean; updatedAt: string }>('PUT', `${tickerPath(ticker)}/icon`, formData)
  },
  removeIcon: (ticker: string) => apiSend<void>('DELETE', `${tickerPath(ticker)}/icon`),
  iconUrl: (ticker: string) => `${tickerPath(ticker)}/icon`,
}
