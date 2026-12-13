import { CheckCircle2, Lock, Pencil, PiggyBank, Plus, Trash2, Wallet } from 'lucide-react'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { PocketFormDialog } from '../components/PocketFormDialog'
import { ConfirmDialog, EmptyState, ErrorAlert, LoadingState, PageHeading } from '../components/ui'
import { useAction, useResource } from '../hooks'
import { pocketApi } from '../pocket/api'
import type { Pocket } from '../pocket/api'
import { usePortfolio } from '../portfolio/PortfolioProvider'
import { formatAmount, formatDate } from '../utils/formatters'

type Confirmation = { kind: 'close' | 'delete'; pocket: Pocket }

/** Seguimiento de bolsillos y CDTs con su rendimiento diario. */
export function PocketsPage() {
  const { t } = useTranslation()
  const { activePortfolio } = usePortfolio()
  const baseCurrency = activePortfolio.baseCurrency
  const [editing, setEditing] = useState<Pocket | 'new' | null>(null)
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null)
  const { data: pockets, error, setError, reload } = useResource(() => pocketApi.list(activePortfolio.id), [activePortfolio.id], t('pockets.loadError'))
  const action = useAction(setError)

  const confirmAction = ({ kind, pocket }: Confirmation) => action.run(async () => {
    await (kind === 'close' ? pocketApi.close(activePortfolio.id, pocket.id) : pocketApi.remove(activePortfolio.id, pocket.id))
    setConfirmation(null)
    void reload()
  }, t('pockets.actionError'))

  const openPockets = pockets?.filter((pocket) => pocket.status !== 'CLOSED')
  const totalBalance = openPockets?.reduce((sum, pocket) => sum + (pocket.balanceBase ?? 0), 0) ?? 0
  const totalYield = openPockets?.reduce((sum, pocket) => sum + (pocket.accruedYieldBase ?? 0), 0) ?? 0
  const missingFx = openPockets?.some((pocket) => pocket.balanceBase == null) ?? false
  /** Equivalente en la moneda del portafolio, solo para bolsillos en otra moneda. */
  const baseNote = (pocket: Pocket, value: number | null) => pocket.currency !== baseCurrency && value != null
    && <small className="block-note">{money(value, baseCurrency)}</small>

  return (
    <div className="operations-page page-enter">
      <PageHeading section="pockets" className="operations-heading">
        <div className="operations-heading__actions">
          <button className="secondary-button" type="button" onClick={() => setEditing('new')}>
            <Plus size={16} /> {t('pockets.add')}
          </button>
        </div>
      </PageHeading>

      {error && <ErrorAlert message={error} />}
      {!pockets && !error && <LoadingState label={t('pockets.loading')} />}

      {pockets && (
        <section className="operations-book">
          <div className="operations-summary">
            <span>{t('pockets.totalBalance')}</span>
            <strong>{money(totalBalance, baseCurrency)}</strong>
            <small>{t('pockets.totalYield', { amount: money(totalYield, baseCurrency) })}</small>
            {missingFx && <small>{t('pockets.missingFx')}</small>}
          </div>

          {pockets.length === 0 ? (
            <EmptyState icon={PiggyBank} title={t('pockets.emptyTitle')} body={t('pockets.emptyBody')}>
              <div className="empty-actions">
                <button className="secondary-button" type="button" onClick={() => setEditing('new')}>
                  {t('pockets.add')} <Plus size={16} />
                </button>
              </div>
            </EmptyState>
          ) : (
            <div className="operations-table-wrap scrollable-table">
              <table className="operations-table">
                <thead>
                  <tr>
                    {['name', 'principal', 'rate', 'dates', 'status', 'yield', 'balance'].map((column) => <th key={column}>{t(`pockets.table.${column}`)}</th>)}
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
                        {baseNote(pocket, pocket.accruedYieldBase)}
                        {pocket.status === 'ACTIVE' && pocket.dailyYield > 0
                          && <small className="block-note">{t('pockets.daily', { amount: money(pocket.dailyYield, pocket.currency) })}</small>}
                      </td>
                      <td className="numeric-cell">
                        <strong>{money(pocket.balance, pocket.currency)}</strong>
                        {baseNote(pocket, pocket.balanceBase)}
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
                          {pocket.deletable && (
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
          onSaved={() => { setEditing(null); void reload() }}
        />
      )}
      {/* El texto de borrado advierte que también se eliminan los rendimientos del bolsillo. */}
      {confirmation && (
        <ConfirmDialog
          titleId="pocket-confirm-title"
          icon={confirmation.kind === 'close' ? Lock : Trash2}
          danger={confirmation.kind === 'delete'}
          title={t(confirmation.kind === 'close' ? 'pockets.confirmCloseTitle' : 'pockets.confirmDeleteTitle')}
          body={t(confirmation.kind === 'close' ? 'pockets.confirmCloseBody' : 'pockets.confirmDeleteBody', { name: confirmation.pocket.name })}
          confirmLabel={t(confirmation.kind === 'close' ? 'pockets.close' : 'pockets.delete')}
          cancelLabel={t('pockets.cancel')}
          busy={action.busy}
          onCancel={() => setConfirmation(null)}
          onConfirm={() => void confirmAction(confirmation)}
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

function money(value: number, currency: string) {
  return `${formatAmount(value)} ${currency}`
}

function rate(value: number) {
  return new Intl.NumberFormat('es-CO', { maximumFractionDigits: 4 }).format(value)
}
