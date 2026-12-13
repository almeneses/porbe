import { Calculator } from 'lucide-react'
import { useState } from 'react'
import type { FormEvent, ReactElement } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiRequestError, errorMessage } from '../auth/api'
import { isOperationValidationPayload, portfolioApi } from '../portfolio/api'
import type { OperationInput, OperationTypeCode, PortfolioOperation } from '../portfolio/api'
import { todayInBogota } from '../utils/formatters'
import { FormDialog, FormField } from './ui'

const OPERATION_TYPES: OperationTypeCode[] = ['compra', 'venta', 'dividendo', 'depósito', 'retiro', 'compra USD', 'venta USD']

/** Opciones traducidas de tipo de operación, usadas por el formulario y los filtros del libro. */
export function OperationTypeOptions() {
  const { t } = useTranslation()
  return <>{OPERATION_TYPES.map((type) => <option key={type} value={type}>{t(`operations.types.${type}`)}</option>)}</>
}

interface OperationFormDialogProps {
  portfolioId: number
  operation: PortfolioOperation | null
  onClose: () => void
  onSaved: () => void
}

interface FormState {
  date: string
  type: OperationTypeCode
  ticker: string
  name: string
  quantity: string
  unitPrice: string
  commission: string
  totalAmount: string
  notes: string
  currency: 'COP' | 'USD'
}

/** Formulario modal compartido por la creación y edición manual. */
export function OperationFormDialog({ portfolioId, operation, onClose, onSaved }: OperationFormDialogProps) {
  const { t } = useTranslation()
  const [form, setForm] = useState<FormState>(() => initialForm(operation))
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const { cashOperation, exchange } = operationKind(form.type)
  const canCalculate = !cashOperation && form.quantity !== '' && form.unitPrice !== ''

  const setField = (field: keyof FormState, value: string) => {
    setForm((current) => ({ ...current, [field]: value }))
    setFieldErrors((current) => {
      if (!current[field]) return current
      const next = { ...current }
      delete next[field]
      return next
    })
  }

  /** Calcula el total con la misma fórmula que valida el backend. */
  const calculateTotal = () => {
    const quantity = Number(form.quantity)
    const price = Number(form.unitPrice)
    const commission = Number(form.commission || 0)
    if (!Number.isFinite(quantity) || !Number.isFinite(price) || !Number.isFinite(commission)) return
    const gross = quantity * price
    const total = form.type === 'compra' || form.type === 'compra USD' ? gross + commission : gross - commission
    setField('totalAmount', Math.max(0, total).toFixed(2))
  }

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setSaving(true)
    setError(null)
    setFieldErrors({})
    try {
      const payload = formPayload(form)
      if (operation) {
        await portfolioApi.updateOperation(portfolioId, operation.id, payload)
      } else {
        await portfolioApi.createOperation(portfolioId, payload)
      }
      onSaved()
    } catch (requestError) {
      if (requestError instanceof ApiRequestError && isOperationValidationPayload(requestError.payload)) {
        setFieldErrors(Object.fromEntries(requestError.payload.errors.map((item) => [item.field, item.message])))
        setError(requestError.payload.message)
      } else {
        setError(errorMessage(requestError, t('operations.form.saveError')))
      }
    } finally {
      setSaving(false)
    }
  }

  const field = (name: keyof FormState, label: string, input: ReactElement, className = '') => (
    <FormField
      label={t(`operations.form.${label}`)}
      error={fieldErrors[name]}
      className={`operation-form__field ${fieldErrors[name] ? 'operation-form__field--error' : ''} ${className}`}
    >
      {input}
    </FormField>
  )
  const numberInput = (name: 'quantity' | 'unitPrice' | 'commission', step: string) => (
    <input type="number" min="0" step={step} value={form[name]} onChange={(event) => setField(name, event.target.value)} />
  )

  return (
    <FormDialog
      titleId="operation-dialog-title"
      eyebrow={t(operation ? 'operations.form.editEyebrow' : 'operations.form.createEyebrow')}
      title={t(operation ? 'operations.form.editTitle' : 'operations.form.createTitle')}
      subtitle={t('operations.form.subtitle')}
      closeLabel={t('operations.form.close')}
      cancelLabel={t('operations.cancel')}
      submitLabel={t(operation ? 'operations.form.saveChanges' : 'operations.form.create')}
      error={error}
      saving={saving}
      note={operation && <p className="operation-form__origin">{t('operations.form.origin', { source: operation.sourceType === 'MANUAL' ? t('operations.manual') : operation.sourceFilename })}</p>}
      onClose={onClose}
      onSubmit={submit}
    >
      {field('date', 'date', <input type="date" max={todayInBogota()} value={form.date} onChange={(event) => setField('date', event.target.value)} />)}
      {field('type', 'type', <select value={form.type} onChange={(event) => setField('type', event.target.value)}><OperationTypeOptions /></select>)}
      {!cashOperation && !exchange && <>
        {field('ticker', 'ticker', <input value={form.ticker} placeholder="ECOPETROL.CL" maxLength={30} onChange={(event) => setField('ticker', event.target.value.toUpperCase())} />)}
        {field('name', 'name', <input value={form.name} maxLength={160} onChange={(event) => setField('name', event.target.value)} />)}
      </>}
      {field('currency', 'currency', <select disabled={cashOperation || exchange} value={cashOperation || exchange ? 'COP' : form.currency} onChange={(event) => setField('currency', event.target.value)}><option value="COP">COP</option><option value="USD">USD</option></select>)}
      {exchange && <p>{t('operations.form.exchangeHint')}</p>}
      {!cashOperation && <>
        {field('quantity', exchange ? 'usdQuantity' : 'quantity', numberInput('quantity', 'any'))}
        {field('unitPrice', exchange ? 'exchangeRate' : 'unitPrice', numberInput('unitPrice', 'any'))}
        {field('commission', 'commission', numberInput('commission', '0.01'))}
      </>}
      {field('totalAmount', 'totalAmount', <div className="amount-input"><input type="number" min="0" step="0.01" value={form.totalAmount} onChange={(event) => setField('totalAmount', event.target.value)} />{canCalculate && <button type="button" title={t('operations.form.calculate')} aria-label={t('operations.form.calculate')} onClick={calculateTotal}><Calculator size={16} /></button>}</div>)}
      {field('notes', 'notes', <textarea rows={3} maxLength={1000} value={form.notes} onChange={(event) => setField('notes', event.target.value)} />, 'operation-form__notes')}
    </FormDialog>
  )
}

/** Los movimientos de efectivo no llevan activo ni cantidades; el cambio de moneda solo en COP. */
function operationKind(type: OperationTypeCode) {
  return { cashOperation: type === 'depósito' || type === 'retiro', exchange: type === 'compra USD' || type === 'venta USD' }
}

function initialForm(operation: PortfolioOperation | null): FormState {
  return {
    date: operation?.date ?? todayInBogota(),
    type: operation?.type ?? 'compra',
    ticker: operation?.ticker ?? '',
    name: operation?.name ?? '',
    quantity: operation?.quantity == null ? '' : String(operation.quantity),
    unitPrice: operation?.unitPrice == null ? '' : String(operation.unitPrice),
    commission: operation == null ? '0' : String(operation.commission),
    totalAmount: operation == null ? '' : String(operation.totalAmount),
    notes: operation?.notes ?? '',
    currency: operation?.currency ?? 'COP',
  }
}

function formPayload(form: FormState): OperationInput {
  const { cashOperation, exchange } = operationKind(form.type)
  return {
    currency: cashOperation || exchange ? 'COP' : form.currency,
    date: form.date,
    type: form.type,
    ticker: cashOperation || exchange ? null : blankToNull(form.ticker),
    name: cashOperation || exchange ? null : blankToNull(form.name),
    quantity: cashOperation ? null : numberOrNull(form.quantity),
    unitPrice: cashOperation ? null : numberOrNull(form.unitPrice),
    commission: cashOperation ? 0 : numberOrNull(form.commission) ?? 0,
    totalAmount: numberOrNull(form.totalAmount) ?? 0,
    notes: blankToNull(form.notes),
  }
}

function numberOrNull(value: string) {
  if (value.trim() === '') return null
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed : null
}

function blankToNull(value: string) {
  return value.trim() === '' ? null : value.trim()
}
