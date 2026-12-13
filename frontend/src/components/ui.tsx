import { AlertCircle, LoaderCircle, Save, X } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import type { FormEvent, ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { useTranslation } from 'react-i18next'
import type { PortfolioPosition } from '../portfolio/api'

/** Encabezado de página con antetítulo, título y bajada del espacio de traducción `section`. */
export function PageHeading({ section, title, className, children }: {
  section: string
  title?: string
  className?: string
  children?: ReactNode
}) {
  const { t } = useTranslation()
  return (
    <header className={className ? `page-heading ${className}` : 'page-heading'}>
      <div>
        <span className="eyebrow">{t(`${section}.eyebrow`)}</span>
        <h1>{title ?? t(`${section}.title`)}</h1>
        <p>{t(`${section}.subtitle`)}</p>
      </div>
      {children}
    </header>
  )
}

export function LoadingState({ label, size = 25 }: { label: string; size?: number }) {
  return <div className="page-state"><LoaderCircle className="spin" size={size} /><span>{label}</span></div>
}

export function ErrorState({ message }: { message: string }) {
  return <div className="page-state page-state--error"><AlertCircle size={28} /><strong>{message}</strong></div>
}

export function ErrorAlert({ message }: { message: string }) {
  return <div className="inline-alert inline-alert--error"><AlertCircle size={19} /><strong>{message}</strong></div>
}

/** Estado vacío de una sección con su llamado a la acción. */
export function EmptyState({ as: Tag = 'div', icon: Icon, iconSize = 27, title, body, children }: {
  as?: 'div' | 'section'
  icon: LucideIcon
  iconSize?: number
  title: string
  body: string
  children: ReactNode
}) {
  return <Tag className="operations-empty"><span><Icon size={iconSize} /></span><h2>{title}</h2><p>{body}</p>{children}</Tag>
}

/** Lista de pares etiqueta-valor de las tarjetas móviles; el tercer elemento es la clase del valor. */
export function Details({ items }: { items: Array<[string, ReactNode, string?]> }) {
  return <dl>{items.map(([label, value, className]) => <div key={label}><dt>{label}</dt><dd className={className}>{value}</dd></div>)}</dl>
}

/** Capa modal montada en `body` para quedar por encima de la navegación. */
export function Modal({ children }: { children: ReactNode }) {
  return createPortal(<div className="dialog-backdrop" role="presentation">{children}</div>, document.body)
}

/** Confirmación modal de una acción destructiva o irreversible. */
export function ConfirmDialog({ titleId, icon: Icon, title, body, confirmLabel, cancelLabel, danger = true, busy, onCancel, onConfirm }: {
  titleId: string
  icon: LucideIcon
  title: string
  body: string
  confirmLabel: string
  cancelLabel: string
  danger?: boolean
  busy: boolean
  onCancel: () => void
  onConfirm: () => void
}) {
  return (
    <Modal>
      <section className="confirm-dialog" role="alertdialog" aria-modal="true" aria-labelledby={titleId}>
        <span className="confirm-dialog__icon"><Icon size={22} /></span>
        <h2 id={titleId}>{title}</h2>
        <p>{body}</p>
        <div className="dialog-actions">
          <button className="quiet-button" type="button" disabled={busy} onClick={onCancel}>{cancelLabel}</button>
          <button className={danger ? 'danger-button' : 'secondary-button'} type="button" disabled={busy} onClick={onConfirm}>
            {busy ? <LoaderCircle className="spin" size={16} /> : <Icon size={16} />}
            {confirmLabel}
          </button>
        </div>
      </section>
    </Modal>
  )
}

/** Modal de formulario compartido por la creación y edición de operaciones y bolsillos. */
export function FormDialog({ titleId, eyebrow, title, subtitle, closeLabel, cancelLabel, submitLabel, error, saving, note, onClose, onSubmit, children }: {
  titleId: string
  eyebrow: string
  title: string
  subtitle: string
  closeLabel: string
  cancelLabel: string
  submitLabel: string
  error: string | null
  saving: boolean
  note?: ReactNode
  onClose: () => void
  onSubmit: (event: FormEvent<HTMLFormElement>) => void
  children: ReactNode
}) {
  return (
    <Modal>
      <section className="operation-dialog" role="dialog" aria-modal="true" aria-labelledby={titleId}>
        <header className="operation-dialog__header">
          <div><span className="eyebrow">{eyebrow}</span><h2 id={titleId}>{title}</h2><p>{subtitle}</p></div>
          <button type="button" aria-label={closeLabel} onClick={onClose}><X size={19} /></button>
        </header>
        <form className="operation-form" onSubmit={onSubmit}>
          {error && <div className="inline-alert inline-alert--error"><span>{error}</span></div>}
          <div className="operation-form__grid">{children}</div>
          {note}
          <div className="dialog-actions">
            <button className="quiet-button" type="button" disabled={saving} onClick={onClose}>{cancelLabel}</button>
            <button className="secondary-button" type="submit" disabled={saving}>
              {saving ? <LoaderCircle className="spin" size={16} /> : <Save size={16} />}
              {submitLabel}
            </button>
          </div>
        </form>
      </section>
    </Modal>
  )
}

/** Mantiene etiqueta y error unidos para lectores de pantalla y diseño consistente. */
export function FormField({ label, error, className, children }: { label: string; error?: string; className?: string; children: ReactNode }) {
  const classes = ['operation-form__field', error && 'operation-form__field--error', className].filter(Boolean).join(' ')
  return <label className={classes}><span>{label}</span>{children}{error && <small>{error}</small>}</label>
}

type PositionState = Pick<PortfolioPosition, 'calculationComplete' | 'foreignCurrency' | 'valued' | 'provisionalPrice'>

/** Selecciona la etiqueta más relevante para el estado de una posición actual o semanal. */
export function PositionStatus({ position, closed }: { position: PositionState; closed: boolean }) {
  const { t } = useTranslation()
  const state = !position.calculationComplete
    ? 'issue'
    : position.foreignCurrency
      ? 'foreign'
      : closed
        ? 'closed'
        : !position.valued
          ? 'unpriced'
          : position.provisionalPrice
            ? 'provisional'
            : 'valued'
  return <span className={`position-status position-status--${state}`}>{t(`dashboard.positionStatus.${state}`)}</span>
}
