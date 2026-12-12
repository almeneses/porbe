import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter } from 'react-router-dom'
import '../i18n'
import { pocketApi } from '../pocket/api'
import type { Pocket } from '../pocket/api'
import { PocketsPage } from './PocketsPage'

vi.mock('../portfolio/PortfolioProvider', () => ({
  usePortfolio: () => ({ activePortfolio: { id: 1, baseCurrency: 'COP' } }),
}))
vi.mock('../pocket/api', () => ({
  pocketApi: { list: vi.fn(), create: vi.fn(), update: vi.fn(), close: vi.fn(), remove: vi.fn() },
}))

afterEach(() => { cleanup(); vi.clearAllMocks() })

describe('Página de bolsillos', () => {
  it('muestra el saldo, el rendimiento y el estado de cada bolsillo', async () => {
    vi.mocked(pocketApi.list).mockResolvedValue([pocket()])

    render(<MemoryRouter><PocketsPage /></MemoryRouter>)

    expect(await screen.findByText('Bolsillo de viaje')).toBeInTheDocument()
    expect(screen.getByText('Activo')).toBeInTheDocument()
    expect(screen.getByText(/10 % EA/)).toBeInTheDocument()
    expect(screen.getByText(/Rendimiento acumulado/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Nuevo bolsillo/i })).toBeInTheDocument()
  })

  it('explica cómo empezar cuando todavía no hay bolsillos', async () => {
    vi.mocked(pocketApi.list).mockResolvedValue([])

    render(<MemoryRouter><PocketsPage /></MemoryRouter>)

    expect(await screen.findByText('Aún no tienes bolsillos')).toBeInTheDocument()
    expect(screen.getByText(/Registra los dólares o pesos/)).toBeInTheDocument()
  })
})

function pocket(): Pocket {
  return {
    id: 7,
    name: 'Bolsillo de viaje',
    type: 'BOLSILLO',
    typeLabel: 'Bolsillo',
    currency: 'COP',
    principal: 1000000,
    annualRate: 10,
    startDate: '2026-10-01',
    termDays: 90,
    maturityDate: '2026-12-30',
    status: 'ACTIVE',
    daysAccrued: 30,
    daysRemaining: 60,
    accruedYield: 7900,
    accruedYieldBase: 7900,
    balance: 1007900,
    balanceBase: 1007900,
    dailyYield: 260,
    dailyYieldBase: 260,
    closedAt: null,
    deletable: true,
  }
}
