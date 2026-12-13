import {
  AlertTriangle,
  CalendarRange,
  CandlestickChart,
  CircleDollarSign,
  Landmark,
  LoaderCircle,
  TrendingUp,
  WalletCards,
} from 'lucide-react'
import { lazy, Suspense, useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Details, EmptyState, PageHeading, PositionStatus } from '../components/ui'
import { useResource } from '../hooks'
import { marketDataApi } from '../market/api'
import type { MarketTickerWeeklyCloses, MarketWeeklyCloses } from '../market/api'
import { portfolioApi } from '../portfolio/api'
import type { PortfolioHistory, PortfolioWeeklyPosition, PortfolioWeeklySnapshot } from '../portfolio/api'
import { formatCurrency, formatDate, formatPercentage, formatQuantity, gainClass, moneyOrDash, signedCurrency } from '../utils/formatters'
import { usePortfolio } from '../portfolio/PortfolioProvider'
import { TickerIcon } from '../components/TickerIcon'

const PortfolioHistoryChart = lazy(() => import('../components/PortfolioHistoryChart').then((module) => ({ default: module.PortfolioHistoryChart })))

/** Presenta la evolución semanal consolidada y el detalle histórico por activo. */
export function HistoryPage() {
  const { t } = useTranslation()
  const { activePortfolio } = usePortfolio()
  const [selectedWeek, setSelectedWeek] = useState('')
  const { data: history, error } = useResource(() => portfolioApi.weeklyHistory(activePortfolio.id).then((response) => {
    setSelectedWeek(response.weeks.at(-1)?.weekEnding ?? '')
    return response
  }), [activePortfolio.id], t('history.loadError'), true)
  const marketCloses = useResource(() => marketDataApi.weeklyCloses(activePortfolio.id), [activePortfolio.id], '', true)

  if (error) {
    return <div className="page-state page-state--error"><AlertTriangle size={26} /><p>{error}</p></div>
  }
  if (!history) {
    return <div className="page-state"><LoaderCircle className="spin" size={28} /><p>{t('history.loading')}</p></div>
  }

  const latest = history.weeks.at(-1)
  const selected = history.weeks.find((week) => week.weekEnding === selectedWeek) ?? latest
  const hasOperations = history.operationCount > 0

  return (
    <div className="history-page page-enter">
      <PageHeading section="history" className="history-heading">
        {latest && <div className="system-pill"><span />{t('history.closedAt', { date: formatDate(latest.weekEnding) })}</div>}
      </PageHeading>

      {history.weeks.length === 0 ? (
        <EmptyState
          icon={CalendarRange}
          iconSize={26}
          title={t(hasOperations ? 'history.noWeeksTitle' : 'history.emptyTitle')}
          body={t(hasOperations ? 'history.noWeeksBody' : 'history.emptyBody')}
        >
          <Link className="secondary-button" to={hasOperations ? '/mercado' : '/importar'}>
            {t(hasOperations ? 'history.updatePrices' : 'history.emptyAction')}
          </Link>
        </EmptyState>
      ) : (
        <>
          {latest && !latest.valuationComplete && <HistoryWarning week={latest} currency={history.baseCurrency} />}
          {latest && <HistoryMetrics week={latest} currency={history.baseCurrency} />}

          <section className="history-chart-card">
            <div className="card-heading history-card-heading">
              <div><h2>{t('history.chartTitle')}</h2><p>{t('history.chartSubtitle')}</p></div>
              <span className="history-week-count">{t('history.weekCount', { count: history.weekCount })}</span>
            </div>
            <Suspense fallback={null}>
              <PortfolioHistoryChart weeks={history.weeks} currency={history.baseCurrency} defaultRange={26} />
            </Suspense>
          </section>

          <WeeklyHistorySection weeks={history.weeks} currency={history.baseCurrency} />
          {selected && (
            <WeeklyAssetsSection
              history={history}
              week={selected}
              selectedWeek={selectedWeek}
              onWeekChange={setSelectedWeek}
            />
          )}
        </>
      )}
      <MarketWeeklyClosesSection data={marketCloses.data} error={marketCloses.error === null ? null : t('history.marketClosesError')} />
    </div>
  )
}

/** Resume los principales valores del último cierre semanal disponible. */
function HistoryMetrics({ week, currency }: { week: PortfolioWeeklySnapshot; currency: string }) {
  const { t } = useTranslation()
  const performanceDetail = week.timeWeightedReturn == null ? t('history.performanceUnavailable') : undefined
  const metrics = [
    { label: 'portfolioValue', value: formatCurrency(week.portfolioValue, currency), icon: WalletCards, tone: 'violet' },
    { label: 'timeWeightedReturn', value: formatPercentage(week.timeWeightedReturn), detail: performanceDetail, icon: TrendingUp, tone: 'green' },
    { label: 'annualizedReturn', value: formatPercentage(week.annualizedReturn), detail: performanceDetail, icon: Landmark, tone: 'blue' },
    {
      label: 'totalGain',
      value: formatCurrency(week.totalGain, currency),
      detail: t('history.estimatedReturn', { value: formatPercentage(week.returnRate) }),
      icon: TrendingUp,
      tone: 'green',
    },
    { label: 'cashBalance', value: formatCurrency(week.cashBalance, currency), icon: CircleDollarSign, tone: 'coral' },
    { label: 'dividends', value: formatCurrency(week.dividends, currency), icon: CandlestickChart, tone: 'violet' },
  ]
  return (
    <section className="metric-grid" aria-label={t('history.latestSummary')}>
      {metrics.map(({ label, value, detail, icon: Icon, tone }) => (
        <article className="metric-card" key={label}>
          <span className={`metric-card__icon metric-card__icon--${tone}`}><Icon size={20} /></span>
          <span className="metric-card__label">{t(`history.${label}`)}</span>
          <strong>{value}</strong>
          <small>{detail ?? t('history.weekEnding', { date: formatDate(week.weekEnding) })}</small>
        </article>
      ))}
    </section>
  )
}

/** Señala datos faltantes o monedas que no entran en el total consolidado. */
function HistoryWarning({ week, currency }: { week: PortfolioWeeklySnapshot; currency: string }) {
  const { t } = useTranslation()
  return (
    <section className="portfolio-alert" aria-label={t('history.partialTitle')}>
      <AlertTriangle size={20} />
      <div>
        <strong>{t('history.partialTitle')}</strong>
        {week.unpricedPositions > 0 && <p>{t('history.unpricedWarning', { count: week.unpricedPositions })}</p>}
        {week.foreignCurrencyPositions > 0 && <p>{t('history.foreignWarning', { count: week.foreignCurrencyPositions, currency })}</p>}
        {week.inconsistentPositions > 0 && <p>{t('history.inconsistentWarning', { count: week.inconsistentPositions })}</p>}
      </div>
      {week.unpricedPositions > 0 && <Link to="/mercado">{t('history.updatePrices')}</Link>}
    </section>
  )
}

/** Tabla cronológica de los agregados semanales, con tarjetas equivalentes en móvil. */
function WeeklyHistorySection({ weeks, currency }: { weeks: PortfolioWeeklySnapshot[]; currency: string }) {
  const { t } = useTranslation()
  const descending = [...weeks].reverse()
  const columns = ['date', 'portfolioValue', 'investedCapital', 'dividends', 'cashBalance', 'totalGain', 'returnRate', 'timeWeightedReturn', 'annualizedReturn', 'variation']
  const annualized = (week: PortfolioWeeklySnapshot) => week.annualizedReturn == null ? '—' : formatPercentage(week.annualizedReturn)
  return (
    <section className="history-section">
      <header className="history-section-heading">
        <div><span className="eyebrow">{t('history.weeklyEyebrow')}</span><h2>{t('history.weeklyTitle')}</h2></div>
        <CalendarRange size={22} />
      </header>
      <div className="history-table-wrap">
        <table className="history-table">
          <thead><tr>{columns.map((column) => <th key={column}>{t(`history.${column}`)}</th>)}</tr></thead>
          <tbody>{descending.map((week) => (
            <tr key={week.weekEnding}>
              <td><time dateTime={week.weekEnding}>{formatDate(week.weekEnding)}</time></td>
              <td className="numeric-cell"><strong>{formatCurrency(week.portfolioValue, currency)}</strong></td>
              <td className="numeric-cell">{formatCurrency(week.investedCapital, currency)}</td>
              <td className="numeric-cell">{formatCurrency(week.dividends, currency)}</td>
              <td className="numeric-cell">{formatCurrency(week.cashBalance, currency)}</td>
              <td className={`numeric-cell ${gainClass(week.totalGain)}`}>{formatCurrency(week.totalGain, currency)}</td>
              <td className={`numeric-cell ${gainClass(week.returnRate)}`}>{formatPercentage(week.returnRate)}</td>
              <td className={`numeric-cell ${gainClass(week.timeWeightedReturn)}`}>{formatPercentage(week.timeWeightedReturn)}</td>
              <td className={`numeric-cell ${gainClass(week.annualizedReturn)}`}>{annualized(week)}</td>
              <td className={`numeric-cell ${gainClass(week.nominalVariation)}`}>
                {week.nominalVariation == null
                  ? '—'
                  : <><strong>{signedCurrency(week.nominalVariation, currency)}</strong><small>{formatPercentage(week.percentageVariation)}</small></>}
              </td>
            </tr>
          ))}</tbody>
        </table>
      </div>
      <div className="history-week-cards">{descending.map((week) => (
        <article className="history-week-card" key={week.weekEnding}>
          <div className="history-week-card__top">
            <time dateTime={week.weekEnding}>{formatDate(week.weekEnding)}</time>
            <span className={week.valuationComplete ? 'history-status history-status--complete' : 'history-status'}>
              {t(week.valuationComplete ? 'history.complete' : 'history.partial')}
            </span>
          </div>
          <strong>{formatCurrency(week.portfolioValue, currency)}</strong>
          <Details items={[
            [t('history.investedCapital'), formatCurrency(week.investedCapital, currency)],
            [t('history.cashBalance'), formatCurrency(week.cashBalance, currency)],
            [t('history.totalGain'), formatCurrency(week.totalGain, currency), gainClass(week.totalGain)],
            [t('history.returnRate'), formatPercentage(week.returnRate), gainClass(week.returnRate)],
            [t('history.timeWeightedReturn'), formatPercentage(week.timeWeightedReturn), gainClass(week.timeWeightedReturn)],
            [t('history.annualizedReturn'), annualized(week), gainClass(week.annualizedReturn)],
            [t('history.variation'), week.nominalVariation == null ? '—' : signedCurrency(week.nominalVariation, currency), gainClass(week.nominalVariation)],
          ]} />
        </article>
      ))}</div>
    </section>
  )
}

/** Permite recorrer cada semana y consultar cantidad, cierre y valor por ticker. */
function WeeklyAssetsSection({
  history,
  week,
  selectedWeek,
  onWeekChange,
}: {
  history: PortfolioHistory
  week: PortfolioWeeklySnapshot
  selectedWeek: string
  onWeekChange: (week: string) => void
}) {
  const { t } = useTranslation()
  const columns = ['history.asset', 'dashboard.sector', 'history.quantity', 'history.weeklyClose', 'history.priceDate', 'history.marketValue', 'history.assetGain']
  return (
    <section className="history-section history-assets-section">
      <header className="history-section-heading history-assets-heading">
        <div><span className="eyebrow">{t('history.assetsEyebrow')}</span><h2>{t('history.assetsTitle')}</h2></div>
        <label className="week-selector">
          <span>{t('history.selectWeek')}</span>
          <select value={selectedWeek} onChange={(event) => onWeekChange(event.target.value)}>
            {[...history.weeks].reverse().map((option) => (
              <option key={option.weekEnding} value={option.weekEnding}>{formatDate(option.weekEnding)}</option>
            ))}
          </select>
        </label>
      </header>
      {week.positions.length === 0 ? (
        <div className="history-assets-empty"><CandlestickChart size={25} /><p>{t('history.noAssetsThisWeek')}</p></div>
      ) : (
        <>
          <div className="history-assets-table-wrap">
            <table className="history-assets-table">
              <thead><tr>{columns.map((column) => <th key={column}>{t(column)}</th>)}</tr></thead>
              <tbody>{week.positions.map((position) => <WeeklyAssetRow key={position.ticker} position={position} />)}</tbody>
            </table>
          </div>
          <div className="history-asset-cards">{week.positions.map((position) => (
            <WeeklyAssetCard key={position.ticker} position={position} />
          ))}</div>
        </>
      )}
    </section>
  )
}

function WeeklyAssetRow({ position }: { position: PortfolioWeeklyPosition }) {
  return (
    <tr>
      <td><div className="history-asset"><AssetIdentity position={position} /><AssetStatus position={position} /></div></td>
      <td>{position.sector}</td>
      <td className="numeric-cell">{formatQuantity(position.quantity)}</td>
      <td className="numeric-cell">{moneyOrDash(position.closePrice, position.currency)}</td>
      <td className="numeric-cell">{position.priceDate ? formatDate(position.priceDate) : '—'}</td>
      <td className="numeric-cell"><strong>{moneyOrDash(position.marketValue, position.currency)}</strong></td>
      <td className={`numeric-cell ${gainClass(position.totalGain)}`}>{moneyOrDash(position.totalGain, position.currency)}</td>
    </tr>
  )
}

function WeeklyAssetCard({ position }: { position: PortfolioWeeklyPosition }) {
  const { t } = useTranslation()
  return (
    <article className="history-asset-card">
      <div className="history-asset-card__top"><div className="history-asset"><AssetIdentity position={position} /></div><AssetStatus position={position} /></div>
      <div className="history-asset-card__value"><span>{t('history.marketValue')}</span><strong>{moneyOrDash(position.marketValue, position.currency)}</strong></div>
      <Details items={[
        [t('history.quantity'), formatQuantity(position.quantity)],
        [t('dashboard.sector'), position.sector],
        [t('history.weeklyClose'), moneyOrDash(position.closePrice, position.currency)],
        [t('history.priceDate'), position.priceDate ? formatDate(position.priceDate) : '—'],
        [t('history.assetGain'), moneyOrDash(position.totalGain, position.currency), gainClass(position.totalGain)],
      ]} />
    </article>
  )
}

function AssetIdentity({ position }: { position: PortfolioWeeklyPosition }) {
  return <><TickerIcon ticker={position.ticker} size={34} /><span><strong>{position.ticker}</strong><small>{position.name ?? '—'}</small></span></>
}

function AssetStatus({ position }: { position: PortfolioWeeklyPosition }) {
  return <PositionStatus position={position} closed={position.quantity === 0} />
}

/** Consulta todos los viernes de un ticker sin depender de que existiera posición esa semana. */
function MarketWeeklyClosesSection({ data, error }: { data: MarketWeeklyCloses | null; error: string | null }) {
  const { t } = useTranslation()
  const [selectedTicker, setSelectedTicker] = useState('')
  const selected = data?.tickers.find((ticker) => ticker.ticker === selectedTicker) ?? data?.tickers[0]
  const rows = selected ? [...selected.closes].reverse() : []

  useEffect(() => {
    if (data?.tickers.length && !selectedTicker) setSelectedTicker(data.tickers[0].ticker)
  }, [data, selectedTicker])

  return (
    <section className="history-section market-closes-section">
      <header className="history-section-heading history-assets-heading">
        <div><span className="eyebrow">{t('history.marketClosesEyebrow')}</span><h2>{t('history.marketClosesTitle')}</h2><p>{t('history.marketClosesBody')}</p></div>
        {data && data.tickers.length > 0 && <label className="week-selector"><span>{t('history.selectTicker')}</span><select value={selected?.ticker ?? ''} onChange={(event) => setSelectedTicker(event.target.value)}>{data.tickers.map((ticker) => <option key={ticker.ticker} value={ticker.ticker}>{ticker.ticker}</option>)}</select></label>}
      </header>
      {error && <div className="inline-alert inline-alert--error"><AlertTriangle size={17} /><span>{error}</span></div>}
      {!data && !error && <div className="history-assets-empty"><LoaderCircle className="spin" size={22} /><p>{t('history.marketClosesLoading')}</p></div>}
      {data && data.tickers.length === 0 && <div className="history-assets-empty"><CandlestickChart size={22} /><p>{t('history.marketClosesEmpty')}</p></div>}
      {selected && <WeeklyCloseBook ticker={selected} rows={rows} />}
    </section>
  )
}

function WeeklyCloseBook({ ticker, rows }: { ticker: MarketTickerWeeklyCloses; rows: MarketTickerWeeklyCloses['closes'] }) {
  const { t } = useTranslation()
  return <>
    <div className="market-close-summary"><strong>{ticker.ticker}</strong><span>{ticker.name ?? '—'}</span><small>{ticker.sector} · {t('history.closeCount', { count: rows.length })}</small></div>
    <div className="history-market-table-wrap scrollable-table"><table className="history-market-table"><thead><tr><th>{t('history.date')}</th><th>{t('history.weeklyClose')}</th><th>{t('history.priceDate')}</th><th>{t('history.closeStatus')}</th></tr></thead><tbody>{rows.map((point) => <tr key={point.weekEnding}><td>{formatDate(point.weekEnding)}</td><td className="numeric-cell"><strong>{point.closePrice == null ? '—' : formatCurrency(point.closePrice, ticker.currency ?? 'COP')}</strong></td><td className="numeric-cell">{point.priceDate ? formatDate(point.priceDate) : '—'}</td><td className="numeric-cell"><span className={`history-status${point.closePrice !== null && !point.provisional ? ' history-status--complete' : ''}`}>{t(point.closePrice == null ? 'history.closeMissing' : point.provisional ? 'history.closeProvisional' : 'history.closeFinal')}</span></td></tr>)}</tbody></table></div>
  </>
}
