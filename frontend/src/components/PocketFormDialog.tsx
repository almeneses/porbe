import { LoaderCircle, Save, X } from 'lucide-react'
import { useState } from 'react'
import { createPortal } from 'react-dom'
import { useTranslation } from 'react-i18next'
import { ApiRequestError } from '../auth/api'
import { pocketApi } from '../pocket/api'
import type { Pocket, PocketInput } from '../pocket/api'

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
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  const setField = (field: keyof FormState, value: string) => {
    setForm((current) => ({ ...current, [field]: value }))
    setError(null)
  }

  const submit = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const payload = formPayload(form)
    if (payload == null) {
      setError(t('pockets.form.numberError'))
      return
    }
    setSaving(true)
    setError(null)
    try {
      if (pocket) {
        await pocketApi.update(portfolioId, pocket.id, payload)
      } else {
        await pocketApi.create(portfolioId, payload)
      }
      onSaved()
    } catch (requestError) {
      setError(requestError instanceof ApiRequestError ? requestError.message : t('pockets.form.saveError'))
    } finally {
      setSaving(false)
    }
  }

  return createPortal(
    <div className="dialog-backdrop" role="presentation">
      <section className="operation-dialog" role="dialog" aria-modal="true" aria-labelledby="pocket-dialog-title">
        <header className="operation-dialog__header">
          <div>
            <span className="eyebrow">{t(pocket ? 'pockets.form.editEyebrow' : 'pockets.form.createEyebrow')}</span>
            <h2 id="pocket-dialog-title">{t(pocket ? 'pockets.form.editTitle' : 'pockets.form.createTitle')}</h2>
            <p>{t('pockets.form.subtitle')}</p>
          </div>
          <button type="button" aria-label={t('pockets.form.close')} onClick={onClose}><X size={19} /></button>
        </header>
        <form className="operation-form" onSubmit={submit}>
          {error && <div className="inline-alert inline-alert--error"><span>{error}</span></div>}
          <div className="operation-form__grid">
            <FormField label={t('pockets.form.name')}>
              <input value={form.name} maxLength={120} placeholder={t('pockets.form.namePlaceholder')}
                onChange={(event) => setField('name', event.target.value)} />
            </FormField>
            <FormField label={t('pockets.form.type')}>
              <select value={form.type} onChange={(event) => setField('type', event.target.value)}>
                <option value="BOLSILLO">{t('pockets.types.BOLSILLO')}</option>
                <option value="CDT">{t('pockets.types.CDT')}</option>
              </select>
            </FormField>
            <FormField label={t('pockets.form.currency')}>
              <select value={form.currency} onChange={(event) => setField('currency', event.target.value)}>
                <option value="COP">COP</option>
                <option value="USD">USD</option>
              </select>
            </FormField>
            <FormField label={t('pockets.form.principal')}>
              <input type="number" min="0" step="any" value={form.principal}
                onChange={(event) => setField('principal', event.target.value)} />
            </FormField>
            <FormField label={t('pockets.form.rate')}>
              <input type="number" min="0" max="1000" step="0.01" value={form.annualRate}
                onChange={(event) => setField('annualRate', event.target.value)} />
            </FormField>
            <FormField label={t('pockets.form.term')}>
              <input type="number" min="1" max="3650" step="1" value={form.termDays}
                onChange={(event) => setField('termDays', event.target.value)} />
            </FormField>
            <FormField label={t('pockets.form.startDate')}>
              <input type="date" max={todayInBogota()} value={form.startDate}
                onChange={(event) => setField('startDate', event.target.value)} />
            </FormField>
          </div>
          <p className="operation-form__origin">{t('pockets.form.hint')}</p>
          <div className="dialog-actions">
            <button className="quiet-button" type="button" disabled={saving} onClick={onClose}>{t('pockets.cancel')}</button>
            <button className="secondary-button" type="submit" disabled={saving}>
              {saving ? <LoaderCircle className="spin" size={16} /> : <Save size={16} />}
              {pocket ? t('pockets.form.saveChanges') : t('pockets.form.create')}
            </button>
          </div>
        </form>
      </section>
    </div>,
    document.body,
  )
}

function FormField({ label, children }: { label: string; children: React.ReactNode }) {
  return <label className="operation-form__field"><span>{label}</span>{children}</label>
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

function todayInBogota() {
  return new Intl.DateTimeFormat('en-CA', {
    year: 'numeric', month: '2-digit', day: '2-digit', timeZone: 'America/Bogota',
  }).format(new Date())
}
