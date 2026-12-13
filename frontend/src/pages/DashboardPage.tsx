import {
  AlertTriangle,
  ArrowRight,
  CalendarClock,
  ChartSpline,
  CircleDollarSign,
  Landmark,
  LoaderCircle,
  PiggyBank,
  Sparkles,
  WalletCards,
} from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import { lazy, Suspense, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { useAuth } from '../auth/AuthProvider'
import { Details, PageHeading, PositionStatus } from '../components/ui'
import { useResource } from '../hooks'
import { portfolioApi } from '../portfolio/api'
import type { PortfolioHistory, PortfolioPosition, PortfolioSummary } from '../portfolio/api'
import { formatCurrency, formatDate, formatPercentage, formatQuantity, gainClass, moneyOrDash } from '../utils/formatters'
import { usePortfolio } from '../portfolio/PortfolioProvider'
import { TickerIcon } from '../components/TickerIcon'

// Los gráficos se descargan aparte para que el resumen pinte primero sus cifras.
const PortfolioHistoryChart = lazy(() => import('../components/PortfolioHistoryChart').then((module) => ({ default: module.PortfolioHistoryChart })))
const PortfolioAnalyticsCharts = lazy(() => import('../components/PortfolioAnalyticsCharts').then((module) => ({ default: module.PortfolioAnalyticsCharts })))

type MoneyWeightedKey = 'totalMoneyWeightedReturn' | 'yearMoneyWeightedReturn' | 'annualizedMoneyWeightedReturn'
type Metric = { key: string; value: string; detail: string; icon: LucideIcon; tone: string; detailOnMobile?: boolean }

/** Presenta la valoración actual, alertas y posiciones calculadas del portafolio. */
export function DashboardPage() {
  const { t } = useTranslation()
  const { user } = useAuth()
  const { activePortfolio } = usePortfolio()
  const { data: summary, error } = useResource(() => portfolioApi.summary(activePortfolio.id), [activePortfolio.id], t('dashboard.loadError'), true)
  const historyResource = useResource(() => portfolioApi.weeklyHistory(activePortfolio.id), [activePortfolio.id], '', true)
  const history = historyResource.data
  const historyError = historyResource.error === null ? null : t('dashboard.historyLoadError')

  const performance = useMemo(() => {
    const valued = summary?.positions.filter((position) => position.returnRate !== null) ?? []
    if (valued.length === 0) return { best: null, worst: null }
    return {
      best: valued.reduce((current, position) => position.returnRate! > current.returnRate! ? position : current),
      worst: valued.reduce((current, position) => position.returnRate! < current.returnRate! ? position : current),
    }
  }, [summary])

  const hasOperations = Boolean(summary?.operationCount)
  const currency = summary?.baseCurrency ?? 'COP'
  const money = (value: number | undefined) => value === undefined ? '—' : formatCurrency(value, currency)
  const latestWeek = history?.weeks.at(-1)
  const weeklyDetail = (key: string) => t(latestWeek && latestWeek.timeWeightedReturn == null ? 'history.performanceUnavailable' : key)
  /** Las tres tasas MWR comparten formato: guion si no hay tasa calculable, fecha de corte si la hay. */
  const moneyWeighted = (key: MoneyWeightedKey, icon: LucideIcon, tone: string): Metric => ({
    key,
    detailOnMobile: true,
    value: formatPercentage(history?.[key]),
    detail: history?.[key] == null
      ? t('dashboard.mwrUnavailable')
      : t(`dashboard.${key}Detail`, { year: latestWeek?.weekEnding.slice(0, 4), date: formatDate(latestWeek!.weekEnding) }),
    icon,
    tone,
  })
  const metrics: Metric[] = [
    {
      key: 'portfolioValue',
      value: money(summary?.portfolioValue),
      detail: summary?.valuationDate ? t('dashboard.valuedAt', { date: formatDate(summary.valuationDate) }) : t('dashboard.noValuationDate'),
      icon: WalletCards,
      tone: 'violet',
    },
    {
      key: 'investedCapital',
      value: money(summary?.costBasis),
      detail: t('dashboard.openPositions', { count: summary?.openPositionCount ?? 0 }),
      icon: Landmark,
      tone: 'blue',
    },
    {
      key: 'timeWeightedReturn',
      value: latestWeek ? formatPercentage(latestWeek.timeWeightedReturn) : '—',
      detail: weeklyDetail('dashboard.timeWeightedReturnDetail'),
      icon: ChartSpline,
      tone: 'green',
    },
    {
      key: 'annualizedReturn',
      value: latestWeek?.annualizedReturn == null ? '—' : formatPercentage(latestWeek.annualizedReturn),
      detail: weeklyDetail('dashboard.annualizedReturnDetail'),
      icon: CalendarClock,
      tone: 'blue',
    },
    moneyWeighted('totalMoneyWeightedReturn', ChartSpline, 'green'),
    moneyWeighted('yearMoneyWeightedReturn', ChartSpline, 'green'),
    moneyWeighted('annualizedMoneyWeightedReturn', CalendarClock, 'blue'),
    {
      key: 'availableCash',
      value: money(summary?.cashBalance),
      detail: summary ? t('dashboard.netContributions', { value: formatCurrency(summary.netContributions, currency) }) : t('dashboard.calculating'),
      icon: CircleDollarSign,
      tone: 'coral',
    },
    { key: 'dividends', value: money(summary?.dividends), detail: t('dashboard.dividendsDetail'), icon: Sparkles, tone: 'violet' },
  ]

  return (
    <div className="dashboard page-enter">
      <PageHeading section="dashboard" title={t('dashboard.greeting', { name: user?.username })}>
        <div className="system-pill"><span /> {t('dashboard.status')}</div>
      </PageHeading>

      {error && <div className="portfolio-alert portfolio-alert--error"><AlertTriangle size={19} /><span>{error}</span></div>}

      <section className="metric-grid" aria-label={t('dashboard.summaryLabel')}>
        {metrics.map(({ key, value, detail, detailOnMobile, icon: Icon, tone }) => (
          <article className={`metric-card${detailOnMobile ? ' metric-card--detailed' : ''}`} key={key}>
            <span className={`metric-card__icon metric-card__icon--${tone}`}><Icon size={20} /></span>
            <span className="metric-card__label">{t(`dashboard.${key}`)}</span>
            <strong>{value}</strong>
            <small>{summary ? detail : t('dashboard.calculating')}</small>
          </article>
        ))}
      </section>

      {summary && hasOperations && !summary.valuationComplete && <ValuationAlert summary={summary} />}

      <section className="dashboard-grid">
        <article className="chart-card">
          <div className="card-heading">
            <div>
              <h2>{t('dashboard.chartTitle')}</h2>
              <p>{t('dashboard.chartSubtitle')}</p>
            </div>
            {history && history.weeks.length > 0 && (
              <Link className="chart-detail-link" to="/historico">{t('dashboard.viewHistory')} <ArrowRight size={14} /></Link>
            )}
          </div>
          {summary && history && history.weeks.length > 0 ? (
            <Suspense fallback={null}>
              <PortfolioHistoryChart weeks={history.weeks} currency={history.baseCurrency} defaultRange={26} />
            </Suspense>
          ) : (
            <ChartPlaceholder summary={summary} history={history} historyError={historyError} />
          )}
        </article>

        <aside className="foundation-card">
          <span className="foundation-card__icon"><Sparkles size={23} /></span>
          <span className="eyebrow">{t('dashboard.performanceEyebrow')}</span>
          <h2>{performance.best?.ticker ?? t('dashboard.noPerformanceTitle')}</h2>
          <p>{performance.best
            ? t('dashboard.bestResult', { value: formatPercentage(performance.best.returnRate!) })
            : t('dashboard.noPerformanceBody')}</p>
          <ul>
            <li><span /> {t('dashboard.worstResult')}: <strong>{performance.worst?.ticker ?? '—'}</strong></li>
            <li><span /> {t('dashboard.dividends')}: <strong>{money(summary?.dividends)}</strong></li>
            <li><span /> {t('dashboard.realizedGain')}: <strong>{money(summary?.realizedGain)}</strong></li>
            <li><span /> {t('dashboard.unrealizedGain')}: <strong>{money(summary?.unrealizedGain)}</strong></li>
          </ul>
        </aside>
      </section>

      {summary && summary.positions.length > 0 && <Suspense fallback={null}><PortfolioAnalyticsCharts summary={summary} /></Suspense>}
      {summary && summary.positions.length > 0 && <PositionsSection summary={summary} />}
    </div>
  )
}

/** Ocupa el espacio del gráfico mientras calcula, si falló el histórico o si aún no hay semanas. */
function ChartPlaceholder({ summary, history, historyError }: {
  summary: PortfolioSummary | null
  history: PortfolioHistory | null
  historyError: string | null
}) {
  const { t } = useTranslation()
  const hasOperations = Boolean(summary?.operationCount)
  return (
    <div className="empty-chart">
      <div className="empty-chart__grid" />
      <div className="empty-chart__content">
        {!summary || (!history && !historyError) ? (
          <><LoaderCircle className="spin" size={26} /><p>{t('dashboard.calculating')}</p></>
        ) : historyError ? (
          <>
            <span className="empty-chart__icon"><AlertTriangle size={25} /></span>
            <h3>{t('dashboard.chartUnavailableTitle')}</h3>
            <p>{historyError}</p>
            <Link className="secondary-button" to="/historico">{t('dashboard.retryInHistory')}</Link>
          </>
        ) : (
          <>
            <span className="empty-chart__icon"><PiggyBank size={25} /></span>
            <h3>{t(hasOperations ? 'dashboard.readyTitle' : 'dashboard.emptyTitle')}</h3>
            <p>{t(hasOperations ? 'dashboard.readyBody' : 'dashboard.emptyBody', {
              count: summary.operationCount,
              positions: summary.openPositionCount,
            })}</p>
            <Link className="secondary-button" to={hasOperations ? (summary.valuationComplete ? '/historico' : '/mercado') : '/importar'}>
              {t(hasOperations ? (summary.valuationComplete ? 'dashboard.viewHistory' : 'dashboard.readyAction') : 'dashboard.emptyAction')}
            </Link>
          </>
        )}
      </div>
    </div>
  )
}

/** Explica por qué el total mostrado es parcial y cómo completarlo. */
function ValuationAlert({ summary }: { summary: PortfolioSummary }) {
  const { t } = useTranslation()
  return (
    <section className="portfolio-alert" aria-label={t('dashboard.partialTitle')}>
      <AlertTriangle size={20} />
      <div>
        <strong>{t('dashboard.partialTitle')}</strong>
        {summary.unpricedPositions > 0 && <p>{t('dashboard.unpricedWarning', { count: summary.unpricedPositions })}</p>}
        {summary.positions.some((position) => position.ticker === 'COP=X') && <p>{t('dashboard.usdValuationHint')}</p>}
        {summary.foreignCurrencyPositions > 0 && <p>{t('dashboard.foreignWarning', { count: summary.foreignCurrencyPositions, currency: summary.baseCurrency })}</p>}
        {summary.issues.map((issue) => <p key={`${issue.ticker}-${issue.code}`}><b>{issue.ticker}:</b> {issue.message}</p>)}
      </div>
      {summary.unpricedPositions > 0 && <Link to="/mercado">{t('dashboard.updatePrices')} <ArrowRight size={15} /></Link>}
    </section>
  )
}

/** Renderiza las posiciones en tabla para PC y tarjetas para pantallas pequeñas. */
function PositionsSection({ summary }: { summary: PortfolioSummary }) {
  const { t } = useTranslation()
  const columns = ['asset', 'sector', 'quantity', 'averageCost', 'lastPrice', 'marketValue', 'gain', 'return']
  return (
    <section className="positions-section">
      <header className="positions-heading">
        <div><span className="eyebrow">{t('dashboard.positionsEyebrow')}</span><h2>{t('dashboard.positionsTitle')}</h2></div>
        <span>{t('dashboard.positionCount', { count: summary.positions.length })}</span>
      </header>
      <div className="positions-table-wrap">
        <table className="positions-table">
          <thead><tr>{columns.map((column) => <th key={column}>{t(`dashboard.${column}`)}</th>)}</tr></thead>
          <tbody>{summary.positions.map((position) => <PositionRow key={position.ticker} position={position} />)}</tbody>
        </table>
      </div>
      <div className="position-cards">{summary.positions.map((position) => <PositionCard key={position.ticker} position={position} />)}</div>
    </section>
  )
}

/** Fila de posición para la presentación tabular de escritorio. */
function PositionRow({ position }: { position: PortfolioPosition }) {
  return (
    <tr>
      <td><PositionAsset position={position} /></td>
      <td>{position.sector}</td>
      <td className="numeric-cell">{formatQuantity(position.quantity)}</td>
      <td className="numeric-cell">{moneyOrDash(position.averageCost, position.currency)}</td>
      <td className="numeric-cell">{moneyOrDash(position.lastPrice, position.currency)}</td>
      <td className="numeric-cell"><strong>{moneyOrDash(position.marketValue, position.currency)}</strong></td>
      <td className={`numeric-cell ${gainClass(position.totalGain)}`}>{moneyOrDash(position.totalGain, position.currency)}</td>
      <td className={`numeric-cell ${gainClass(position.returnRate)}`}>{position.returnRate == null ? '—' : formatPercentage(position.returnRate)}</td>
    </tr>
  )
}

/** Tarjeta equivalente para mantener legible la posición en móvil. */
function PositionCard({ position }: { position: PortfolioPosition }) {
  const { t } = useTranslation()
  return (
    <article className="position-card">
      <div className="position-card__top"><PositionAsset position={position} /></div>
      <div className="position-card__value"><span>{t('dashboard.marketValue')}</span><strong>{moneyOrDash(position.marketValue, position.currency)}</strong></div>
      <Details items={[
        [t('dashboard.quantity'), formatQuantity(position.quantity)],
        [t('dashboard.sector'), position.sector],
        [t('dashboard.averageCost'), moneyOrDash(position.averageCost, position.currency)],
        [t('dashboard.lastPrice'), moneyOrDash(position.lastPrice, position.currency)],
        [t('dashboard.gain'), moneyOrDash(position.totalGain, position.currency), gainClass(position.totalGain)],
      ]} />
    </article>
  )
}

/** Identificación compacta del activo y estado de su valoración. */
function PositionAsset({ position }: { position: PortfolioPosition }) {
  return (
    <div className="position-asset">
      <TickerIcon ticker={position.ticker} />
      <span><strong>{position.ticker}</strong><small>{position.name ?? '—'}</small></span>
      <PositionStatus position={position} closed={position.closed} />
    </div>
  )
}
