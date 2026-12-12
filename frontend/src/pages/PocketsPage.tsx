import { AlertCircle, CheckCircle2, LoaderCircle, Lock, Pencil, PiggyBank, Plus, Trash2, Wallet } from 'lucide-react'
import { useEffect, useState } from 'react'
import { createPortal } from 'react-dom'
import { useTranslation } from 'react-i18next'
import { ApiRequestError } from '../auth/api'
import { PocketFormDialog } from '../components/PocketFormDialog'
import { pocketApi } from '../pocket/api'
import type { Pocket } from '../pocket/api'
import { usePortfolio } from '../portfolio/PortfolioProvider'
import { formatAmount, formatDate } from '../utils/formatters'

type Confirmation = { kind: 'close' | 'delete'; pocket: Pocket }

/** Seguimiento de bolsillos y CDTs con su rendimiento diario. */
export function PocketsPage() {
  const { t } = useTranslation()
  const { activePortfolio } = usePortfolio()
  const [pockets, setPockets] = useState<Pocket[] | null>(null)
  const [editing, setEditing] = useState<Pocket | 'new' | null>(null)
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [reload, setReload] = useState(0)

  useEffect(() => {
    let active = true
    setError(null)
    pocketApi.list(activePortfolio.id)
      .then((items) => { if (active) setPockets(items) })
      .catch((requestError) => {
        if (active) setError(requestError instanceof ApiRequestError ? requestError.message : t('pockets.loadError'))
      })
    return () => { active = false }
  }, [activePortfolio.id, reload, t])

  const refresh = () => setReload((value) => value + 1)

  const confirmAction = async () => {
    if (!confirmation) return
    setBusy(true)
    setError(null)
    try {
      if (confirmation.kind === 'close') {
        await pocketApi.close(activePortfolio.id, confirmation.pocket.id)
      } else {
        await pocketApi.remove(activePortfolio.id, confirmation.pocket.id)
      }
      setConfirmation(null)
      refresh()
    } catch (requestError) {
      setError(requestError instanceof ApiRequestError ? requestError.message : t('pockets.actionError'))
    } finally {
      setBusy(false)
    }
  }

  const openPockets = pockets?.filter((pocket) => pocket.status !== 'CLOSED')
  const totalBalance = openPockets?.reduce((sum, pocket) => sum + (pocket.balanceBase ?? 0), 0) ?? 0
  const totalYield = openPockets?.reduce((sum, pocket) => sum + (pocket.accruedYieldBase ?? 0), 0) ?? 0
  const missingFx = openPockets?.some((pocket) => pocket.balanceBase == null) ?? false

  return (
    <div className="operations-page page-enter">
      <header className="page-heading operations-heading">
        <div>
          <span className="eyebrow">{t('pockets.eyebrow')}</span>
          <h1>{t('pockets.title')}</h1>
          <p>{t('pockets.subtitle')}</p>
        </div>
        <div className="operations-heading__actions">
          <button className="secondary-button" type="button" onClick={() => setEditing('new')}>
            <Plus size={16} /> {t('pockets.add')}
          </button>
        </div>
      </header>

      {error && <div className="inline-alert inline-alert--error"><AlertCircle size={19} /><strong>{error}</strong></div>}
      {!pockets && !error && <div className="page-state"><LoaderCircle className="spin" size={25} /><span>{t('pockets.loading')}</span></div>}

      {pockets && (
        <section className="operations-book">
          <div className="operations-summary">
            <span>{t('pockets.totalBalance')}</span>
            <strong>{money(totalBalance, activePortfolio.baseCurrency)}</strong>
            <small>{t('pockets.totalYield', { amount: money(totalYield, activePortfolio.baseCurrency) })}</small>
            {missingFx && <small>{t('pockets.missingFx')}</small>}
          </div>

          {pockets.length === 0 ? (
            <div className="operations-empty">
              <span><PiggyBank size={27} /></span>
              <h2>{t('pockets.emptyTitle')}</h2>
              <p>{t('pockets.emptyBody')}</p>
              <div className="empty-actions">
                <button className="secondary-button" type="button" onClick={() => setEditing('new')}>
                  {t('pockets.add')} <Plus size={16} />
                </button>
              </div>
            </div>
          ) : (
            <div className="operations-table-wrap scrollable-table">
              <table className="operations-table">
                <thead>
                  <tr>
                    <th>{t('pockets.table.name')}</th>
                    <th>{t('pockets.table.principal')}</th>
                    <th>{t('pockets.table.rate')}</th>
                    <th>{t('pockets.table.dates')}</th>
                    <th>{t('pockets.table.status')}</th>
                    <th>{t('pockets.table.yield')}</th>
                    <th>{t('pockets.table.balance')}</th>
                    <th />
                  </tr>
                </thead>
                <tbody>
                  {pockets.map((pocket) => (
                    <tr key={pocket.id}>
                      <td>
                        <div className="operation-asset">
                          <span className="pocket-icon"><Wallet size={17} /></span>
                          <span>
                            <strong>{pocket.name}</strong>
                            <small>{pocket.typeLabel}</small>
                          </span>
                        </div>
                      </td>
                      <td className="numeric-cell">
                        <strong>{money(pocket.principal, pocket.currency)}</strong>
                        <small className="block-note">{pocket.currency}</small>
                      </td>
                      <td className="numeric-cell">
                        <strong>{rate(pocket.annualRate)} % EA</strong>
                        <small className="block-note">{t('pockets.days', { count: pocket.termDays })}</small>
                      </td>
                      <td>
                        <strong>{formatDate(pocket.startDate)}</strong>
                        <small className="block-note">{t('pockets.until', { date: formatDate(pocket.maturityDate) })}</small>
                      </td>
                      <td><StatusBadge status={pocket.status} /></td>
                      <td className="numeric-cell">
                        <strong className="positive">+ {money(pocket.accruedYield, pocket.currency)}</strong>
                        {pocket.currency !== activePortfolio.baseCurrency && pocket.accruedYieldBase != null
                          && <small className="block-note">{money(pocket.accruedYieldBase, activePortfolio.baseCurrency)}</small>}
                        {pocket.status === 'ACTIVE' && pocket.dailyYield > 0
                          && <small className="block-note">{t('pockets.daily', { amount: money(pocket.dailyYield, pocket.currency) })}</small>}
                      </td>
                      <td className="numeric-cell">
                        <strong>{money(pocket.balance, pocket.currency)}</strong>
                        {pocket.currency !== activePortfolio.baseCurrency && pocket.balanceBase != null
                          && <small className="block-note">{money(pocket.balanceBase, activePortfolio.baseCurrency)}</small>}
                      </td>
                      <td>
                        <div className="row-actions">
                          {pocket.status !== 'CLOSED' && (
                            <>
                              <button type="button" aria-label={t('pockets.edit')} title={t('pockets.edit')}
                                onClick={() => setEditing(pocket)}><Pencil size={15} /></button>
                              <button type="button" aria-label={t('pockets.close')} title={t('pockets.close')}
                                onClick={() => setConfirmation({ kind: 'close', pocket })}><Lock size={15} /></button>
                            </>
                          )}
                          {pocket.status === 'CLOSED' && (
                            <button className="row-action--danger" type="button" aria-label={t('pockets.delete')}
                              title={t('pockets.delete')}
                              onClick={() => setConfirmation({ kind: 'delete', pocket })}><Trash2 size={15} /></button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {editing && (
        <PocketFormDialog
          portfolioId={activePortfolio.id}
          pocket={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); refresh() }}
        />
      )}
      {confirmation && (
        <ConfirmDialog
          confirmation={confirmation}
          busy={busy}
          onCancel={() => setConfirmation(null)}
          onConfirm={confirmAction}
        />
      )}
    </div>
  )
}

function StatusBadge({ status }: { status: Pocket['status'] }) {
  const { t } = useTranslation()
  return (
    <span className={`pocket-status pocket-status--${status.toLowerCase()}`}>
      {status === 'CLOSED' ? <Lock size={12} /> : status === 'MATURED' ? <CheckCircle2 size={12} /> : <PiggyBank size={12} />}
      {t(`pockets.status.${status}`)}
    </span>
  )
}

function ConfirmDialog({ confirmation, busy, onCancel, onConfirm }: {
  confirmation: Confirmation
  busy: boolean
  onCancel: () => void
  onConfirm: () => void
}) {
  const { t } = useTranslation()
  const closing = confirmation.kind === 'close'
  return createPortal(
    <div className="dialog-backdrop" role="presentation">
      <section className="confirm-dialog" role="alertdialog" aria-modal="true" aria-labelledby="pocket-confirm-title">
        <span className="confirm-dialog__icon">{closing ? <Lock size={22} /> : <Trash2 size={22} />}</span>
        <h2 id="pocket-confirm-title">{t(closing ? 'pockets.confirmCloseTitle' : 'pockets.confirmDeleteTitle')}</h2>
        <p>{t(closing ? 'pockets.confirmCloseBody' : 'pockets.confirmDeleteBody', { name: confirmation.pocket.name })}</p>
        <div className="dialog-actions">
          <button className="quiet-button" type="button" disabled={busy} onClick={onCancel}>{t('pockets.cancel')}</button>
          <button className={closing ? 'secondary-button' : 'danger-button'} type="button" disabled={busy} onClick={onConfirm}>
            {busy ? <LoaderCircle className="spin" size={16} /> : closing ? <Lock size={16} /> : <Trash2 size={16} />}
            {t(closing ? 'pockets.close' : 'pockets.delete')}
          </button>
        </div>
      </section>
    </div>,
    document.body,
  )
}

function money(value: number, currency: string) {
  return `${formatAmount(value)} ${currency}`
}

function rate(value: number) {
  return new Intl.NumberFormat('es-CO', { maximumFractionDigits: 4 }).format(value)
}
