import {
  AlertCircle,
  ArrowRight,
  CalendarDays,
  ChartNoAxesCombined,
  CheckCircle2,
  CloudDownload,
  Database,
  LoaderCircle,
  ImageUp,
  RefreshCw,
  Save,
  Trash2,
} from 'lucide-react'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { ErrorState, LoadingState, PageHeading } from '../components/ui'
import { useAction, useResource } from '../hooks'
import { marketDataApi } from '../market/api'
import type { MarketDataSyncResult, MarketTickerStatus } from '../market/api'
import { formatCurrency, formatDate, formatDateTime } from '../utils/formatters'
import { usePortfolio } from '../portfolio/PortfolioProvider'
import { TickerIcon } from '../components/TickerIcon'

function sourceName(source: string) {
  return source === 'YAHOO_FINANCE' ? 'Yahoo Finance' : source === 'STOCK_ANALYSIS' ? 'Stock Analysis' : source
}

/** Muestra la cobertura de mercado y permite actualizar precios por proveedor. */
export function MarketDataPage() {
  const { t } = useTranslation()
  const { activePortfolio } = usePortfolio()
  const { data: status, error: loadError, reload } = useResource(() => marketDataApi.status(activePortfolio.id), [activePortfolio.id], t('market.loadError'))
  const [syncResult, setSyncResult] = useState<MarketDataSyncResult | null>(null)
  const sync = useAction()
  const error = sync.error ?? loadError

  // Recarga el estado después de sincronizar para reflejar lo persistido.
  const syncPrices = () => sync.run(async () => {
    setSyncResult(null)
    setSyncResult(await marketDataApi.sync(activePortfolio.id))
    await reload()
  }, t('market.syncError'))

  const hasTickers = Boolean(status?.tickers.length)

  return (
    <div className="market-page page-enter">
      <PageHeading section="market" className="market-heading">
        <button className="secondary-button market-sync" type="button" onClick={syncPrices} disabled={!hasTickers || sync.busy}>
          {sync.busy ? <LoaderCircle className="spin" size={17} /> : <RefreshCw size={17} />}
          {t(sync.busy ? 'market.syncing' : 'market.sync')}
        </button>
      </PageHeading>

      {!status && !error && <LoadingState label={t('market.loading')} />}
      {error && <ErrorState message={error} />}

      {status && !hasTickers && (
        <div className="market-empty">
          <span><ChartNoAxesCombined size={27} /></span>
          <h2>{t('market.emptyTitle')}</h2>
          <p>{t('market.emptyBody')}</p>
          <Link className="secondary-button" to="/importar">{t('market.emptyAction')} <ArrowRight size={16} /></Link>
        </div>
      )}

      {status && hasTickers && (
        <>
          <section className="market-source-bar" aria-label={t('market.sourceLabel')}>
            <div><CloudDownload size={18} /><span>{t('market.sourceLabel')}</span><strong>{status.source.split(', ').map(sourceName).join(' · ')}</strong></div>
            <div><Database size={18} /><span>{t('market.coverage')}</span><strong>{status.tickers.length} {status.tickers.length === 1 ? t('market.asset') : t('market.assets')}</strong></div>
          </section>

          {syncResult && <SyncResult result={syncResult} />}

          <section className="market-grid" aria-label={t('market.assetsLabel')}>
            {status.tickers.map((ticker) => <TickerCard key={ticker.ticker} ticker={ticker} onSaved={reload} />)}
          </section>
        </>
      )}
    </div>
  )
}

/** Resume el resultado agregado e individual de una sincronización. */
function SyncResult({ result }: { result: MarketDataSyncResult }) {
  const { t } = useTranslation()
  const completed = result.totalTickers > 0 && result.successfulTickers === result.totalTickers
  return (
    <section className={`market-result market-result--${completed ? 'success' : 'warning'}`}>
      <div>
        {completed ? <CheckCircle2 size={20} /> : <AlertCircle size={20} />}
        <span><strong>{result.message}</strong><small>{t('market.pointsStored', { count: result.storedPrices })}</small></span>
      </div>
      <ul>
        {result.results.map((item) => (
          <li key={item.ticker}>
            <strong>{item.ticker}</strong>
            <span>{item.message}</span>
          </li>
        ))}
      </ul>
    </section>
  )
}

interface EditorProps {
  ticker: MarketTickerStatus
  onSaved: () => Promise<void>
}

/** Presenta el último precio y la cobertura almacenada de un activo. */
function TickerCard({ ticker, onSaved }: EditorProps) {
  const { t } = useTranslation()
  const hasPrice = ticker.lastPriceDate !== null && ticker.lastClose !== null
  return (
    <article className="market-card">
      <div className="market-card__top">
        <div className="market-card__identity"><TickerIcon key={ticker.iconUpdatedAt ?? ticker.ticker} ticker={ticker.ticker} size={46} /><span className="market-card__ticker">{ticker.ticker}</span></div>
        <span className={`market-status market-status--${hasPrice ? (ticker.provisional ? 'provisional' : 'final') : 'pending'}`}>
          {t(hasPrice ? (ticker.provisional ? 'market.provisional' : 'market.finalClose') : 'market.pending')}
        </span>
      </div>
      <h2>{ticker.name ?? t('market.namePending')}</h2>
      <p>{[ticker.exchange, ticker.currency, sourceName(ticker.source)].filter(Boolean).join(' · ')}</p>
      <div className="market-card__price">
        <span>{t('market.lastPrice')}</span>
        <strong>{hasPrice ? formatCurrency(ticker.lastClose!, ticker.currency ?? 'COP') : '—'}</strong>
      </div>
      <dl>
        <div><dt><CalendarDays size={15} /> {t('market.priceDate')}</dt><dd>{ticker.lastPriceDate ? formatDate(ticker.lastPriceDate) : '—'}</dd></div>
        <div><dt><Database size={15} /> {t('market.storedDays')}</dt><dd>{ticker.storedDays}</dd></div>
      </dl>
      <SectorEditor ticker={ticker} onSaved={onSaved} />
      <IconEditor ticker={ticker} onSaved={onSaved} />
      <small className="market-card__updated">
        {ticker.lastSyncedAt ? t('market.updatedAt', { date: formatDateTime(ticker.lastSyncedAt) }) : t('market.neverUpdated')}
      </small>
    </article>
  )
}

/** Carga, reemplaza o retira el ícono que se reutiliza en toda la aplicación y en los informes. */
function IconEditor({ ticker, onSaved }: EditorProps) {
  const { t } = useTranslation()
  const icon = useAction()

  function upload(file?: File) {
    if (!file) return
    void icon.run(async () => {
      await marketDataApi.updateIcon(ticker.ticker, file)
      await onSaved()
    }, t('market.iconSaveError'))
  }

  const remove = () => icon.run(async () => {
    await marketDataApi.removeIcon(ticker.ticker)
    await onSaved()
  }, t('market.iconRemoveError'))

  return (
    <div className="market-icon-editor">
      <span>{t('market.tickerIcon')}</span>
      <div>
        <label className="quiet-button"><ImageUp size={14} />{t(ticker.hasIcon ? 'market.replaceIcon' : 'market.addIcon')}<input type="file" accept="image/png,image/jpeg" disabled={icon.busy} onChange={(event) => { upload(event.target.files?.[0]); event.target.value = '' }} /></label>
        {ticker.hasIcon && <button className="icon-button" type="button" title={t('market.removeIcon')} aria-label={t('market.removeIcon')} disabled={icon.busy} onClick={remove}>{icon.busy ? <LoaderCircle className="spin" size={14} /> : <Trash2 size={14} />}</button>}
      </div>
      <small>{t('market.iconHint')}</small>
      {icon.error && <small role="alert" className="field-error">{icon.error}</small>}
    </div>
  )
}

/** Guarda una clasificación sectorial reutilizada por el dashboard. */
function SectorEditor({ ticker, onSaved }: EditorProps) {
  const { t } = useTranslation()
  const [sector, setSector] = useState(ticker.sector)
  const save = useAction()
  const unchanged = !sector.trim() || sector.trim() === ticker.sector

  const saveSector = () => {
    if (unchanged) return
    void save.run(async () => {
      await marketDataApi.updateSector(ticker.ticker, sector.trim())
      await onSaved()
    }, t('market.sectorSaveError'))
  }

  return <label className="market-sector"><span>{t('market.sector')}</span><div><input value={sector} maxLength={80} onChange={(event) => setSector(event.target.value)} /><button type="button" aria-label={t('market.saveSector')} title={t('market.saveSector')} disabled={save.busy || unchanged} onClick={saveSector}>{save.busy ? <LoaderCircle className="spin" size={14} /> : <Save size={14} />}</button></div>{save.error && <small role="alert">{save.error}</small>}</label>
}
