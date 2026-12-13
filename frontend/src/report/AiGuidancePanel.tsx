import { LoaderCircle, Save, Sparkles, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useAction, useResource } from '../hooks'
import type { PortfolioDefinition } from '../portfolio/PortfolioProvider'
import { reportApi } from './api'

/** Indicación opcional por portafolio que la IA tendrá en cuenta en el próximo informe. */
export function AiGuidancePanel({ portfolios }: { portfolios: PortfolioDefinition[] }) {
  const { t } = useTranslation()
  const [selectedId, setSelectedId] = useState<number | null>(null)
  const portfolioId = selectedId ?? portfolios[0]?.id
  return (
    <div className="market-schedule-card ai-guidance-card">
      <div className="market-schedule-card__intro"><span><Sparkles size={20} /></span><div><h3>{t('settings.guidanceTitle')}</h3><p>{t('settings.guidanceBody')}</p></div></div>
      <label><span>{t('settings.guidancePortfolio')}</span><select value={portfolioId ?? ''} onChange={(event) => setSelectedId(Number(event.target.value))}>{portfolios.map((portfolio) => <option key={portfolio.id} value={portfolio.id}>{portfolio.name}</option>)}</select></label>
      {portfolioId && <GuidanceForm key={portfolioId} portfolioId={portfolioId} />}
    </div>
  )
}

function GuidanceForm({ portfolioId }: { portfolioId: number }) {
  const { t } = useTranslation()
  const [text, setText] = useState('')
  const loaded = useResource(() => reportApi.aiGuidance(portfolioId).then((saved) => {
    setText(saved.text)
    return saved
  }), [portfolioId], t('settings.guidanceLoadError'))
  const guidance = loaded.data
  const action = useAction()
  const error = action.error ?? loaded.error

  const update = (cancel: boolean) => action.run(async () => {
    const saved = cancel ? await reportApi.cancelAiGuidance(portfolioId) : await reportApi.saveAiGuidance(portfolioId, text)
    loaded.setData(saved)
    setText(saved.text)
    return t(cancel ? 'settings.guidanceCancelled' : 'settings.guidanceSaved')
  }, t('settings.guidanceSaveError'))

  return (
    <form className="ai-guidance-form" aria-label={t('settings.guidanceTitle')} onSubmit={(event) => { event.preventDefault(); void update(false) }}>
      <label><span>{t('settings.guidanceText')}</span><textarea rows={4} maxLength={2000} value={text} onChange={(event) => setText(event.target.value)} placeholder={t('settings.guidancePlaceholder')} required disabled={!guidance || action.busy} /></label>
      <p role="status">{guidance ? t(`settings.guidanceStatus.${guidance.status}`) : t('settings.loading')}</p>
      <p>{t('settings.guidanceHelp')}</p>
      <div className="whatsapp-recipient-actions">
        <button className="secondary-button" type="submit" disabled={!guidance || action.busy || !text.trim()}>{action.busy ? <LoaderCircle className="spin" size={16} /> : <Save size={16} />}{t('settings.guidanceSave')}</button>
        <button className="quiet-button" type="button" disabled={action.busy || guidance?.status !== 'PENDING'} onClick={() => void update(true)}><Trash2 size={16} />{t('settings.guidanceCancel')}</button>
      </div>
      {action.notice && <strong className="settings-feedback" role="status">{action.notice}</strong>}
      {error && <strong className="settings-feedback" role="alert">{error}</strong>}
    </form>
  )
}
