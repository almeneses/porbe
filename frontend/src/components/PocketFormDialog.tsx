import { useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { useAction } from '../hooks'
import { pocketApi } from '../pocket/api'
import type { Pocket, PocketInput } from '../pocket/api'
import { todayInBogota } from '../utils/formatters'
import { FormDialog, FormField } from './ui'

interface PocketFormDialogProps {
  portfolioId: number
  pocket: Pocket | null
  onClose: () => void
  onSaved: () => void
}

interface FormState {
  name: string
  type: 'BOLSILLO' | 'CDT'
  currency: 'COP' | 'USD'
  principal: string
  annualRate: string
  startDate: string
  termDays: string
}

/** Formulario modal para crear o corregir un bolsillo o CDT. */
export function PocketFormDialog({ portfolioId, pocket, onClose, onSaved }: PocketFormDialogProps) {
  const { t } = useTranslation()
  const [form, setForm] = useState<FormState>(() => initialForm(pocket))
  const [numberError, setNumberError] = useState(false)
  const save = useAction()

  const setField = (field: keyof FormState, value: string) => {
    setForm((current) => ({ ...current, [field]: value }))
    setNumberError(false)
    save.clear()
  }

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const payload = formPayload(form)
    setNumberError(payload == null)
    if (payload == null) return
    await save.run(async () => {
      await (pocket ? pocketApi.update(portfolioId, pocket.id, payload) : pocketApi.create(portfolioId, payload))
      onSaved()
    }, t('pockets.form.saveError'))
  }

  const field = (label: string, input: ReactNode) => <FormField label={t(`pockets.form.${label}`)}>{input}</FormField>
  const numberInput = (name: 'principal' | 'annualRate' | 'termDays', limits: { min: string; max?: string; step: string }) => (
    <input type="number" {...limits} value={form[name]} onChange={(event) => setField(name, event.target.value)} />
  )

  return (
    <FormDialog
      titleId="pocket-dialog-title"
      eyebrow={t(pocket ? 'pockets.form.editEyebrow' : 'pockets.form.createEyebrow')}
      title={t(pocket ? 'pockets.form.editTitle' : 'pockets.form.createTitle')}
      subtitle={t('pockets.form.subtitle')}
      closeLabel={t('pockets.form.close')}
      cancelLabel={t('pockets.cancel')}
      submitLabel={t(pocket ? 'pockets.form.saveChanges' : 'pockets.form.create')}
      error={numberError ? t('pockets.form.numberError') : save.error}
      saving={save.busy}
      note={<p className="operation-form__origin">{t('pockets.form.hint')}</p>}
      onClose={onClose}
      onSubmit={submit}
    >
      {field('name', <input value={form.name} maxLength={120} placeholder={t('pockets.form.namePlaceholder')} onChange={(event) => setField('name', event.target.value)} />)}
      {field('type', (
        <select value={form.type} onChange={(event) => setField('type', event.target.value)}>
          <option value="BOLSILLO">{t('pockets.types.BOLSILLO')}</option>
          <option value="CDT">{t('pockets.types.CDT')}</option>
        </select>
      ))}
      {field('currency', (
        <select value={form.currency} onChange={(event) => setField('currency', event.target.value)}>
          <option value="COP">COP</option>
          <option value="USD">USD</option>
        </select>
      ))}
      {field('principal', numberInput('principal', { min: '0', step: 'any' }))}
      {field('rate', numberInput('annualRate', { min: '0', max: '1000', step: '0.01' }))}
      {field('term', numberInput('termDays', { min: '1', max: '3650', step: '1' }))}
      {field('startDate', <input type="date" max={todayInBogota()} value={form.startDate} onChange={(event) => setField('startDate', event.target.value)} />)}
    </FormDialog>
  )
}

function initialForm(pocket: Pocket | null): FormState {
  return {
    name: pocket?.name ?? '',
    type: pocket?.type ?? 'BOLSILLO',
    currency: pocket?.currency ?? 'COP',
    principal: pocket == null ? '' : String(pocket.principal),
    annualRate: pocket == null ? '' : String(pocket.annualRate),
    startDate: pocket?.startDate ?? todayInBogota(),
    termDays: pocket == null ? '90' : String(pocket.termDays),
  }
}

function formPayload(form: FormState): PocketInput | null {
  const principal = Number(form.principal)
  const annualRate = Number(form.annualRate)
  const termDays = Number(form.termDays)
  if (!Number.isFinite(principal) || !Number.isFinite(annualRate) || !Number.isInteger(termDays)) {
    return null
  }
  return {
    name: form.name.trim(),
    type: form.type,
    currency: form.currency,
    principal,
    annualRate,
    startDate: form.startDate,
    termDays,
  }
}
