import { apiRequest } from '../auth/api'

/** Bolsillo o CDT con su rendimiento calculado a hoy. */
export interface Pocket {
  id: number
  name: string
  type: 'BOLSILLO' | 'CDT'
  typeLabel: string
  currency: 'COP' | 'USD'
  principal: number
  annualRate: number
  startDate: string
  termDays: number
  maturityDate: string
  status: 'ACTIVE' | 'MATURED' | 'CLOSED'
  daysAccrued: number
  daysRemaining: number
  accruedYield: number
  accruedYieldBase: number | null
  balance: number
  balanceBase: number | null
  dailyYield: number
  dailyYieldBase: number | null
  closedAt: string | null
  deletable: boolean
}

export interface PocketInput {
  name: string
  type: 'BOLSILLO' | 'CDT'
  currency: 'COP' | 'USD'
  principal: number
  annualRate: number
  startDate: string
  termDays: number
}

export const pocketApi = {
  list: (portfolioId: number) => apiRequest<Pocket[]>(`/api/pockets?portfolioId=${portfolioId}`),
  create: (portfolioId: number, pocket: PocketInput) =>
    apiRequest<Pocket>(`/api/pockets?portfolioId=${portfolioId}`, {
      method: 'POST',
      body: JSON.stringify(pocket),
    }),
  update: (portfolioId: number, id: number, pocket: PocketInput) =>
    apiRequest<Pocket>(`/api/pockets/${id}?portfolioId=${portfolioId}`, {
      method: 'PUT',
      body: JSON.stringify(pocket),
    }),
  close: (portfolioId: number, id: number) =>
    apiRequest<Pocket>(`/api/pockets/${id}/close?portfolioId=${portfolioId}`, { method: 'POST' }),
  remove: (portfolioId: number, id: number) =>
    apiRequest<void>(`/api/pockets/${id}?portfolioId=${portfolioId}`, { method: 'DELETE' }),
}
