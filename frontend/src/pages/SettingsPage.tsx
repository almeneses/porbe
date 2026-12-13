import { BriefcaseBusiness, Clock3, FileText, LoaderCircle, MessageCircleMore, RefreshCw, Save, Send, Sparkles, Trash2 } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import { useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { ErrorState, LoadingState, PageHeading } from '../components/ui'
import { useAction, usePolling, useResource } from '../hooks'
import { marketDataApi } from '../market/api'
import type { WeekDay } from '../market/api'
import { usePortfolio } from '../portfolio/PortfolioProvider'
import type { PortfolioDefinition } from '../portfolio/PortfolioProvider'
import { reportApi } from '../report/api'
import { AiGuidancePanel } from '../report/AiGuidancePanel'
import type { PortfolioReportAiSettings, PortfolioReportSchedule, WhatsAppConnectionStatus, WhatsAppRecipient } from '../report/api'
import { formatDateTime } from '../utils/formatters'

const WEEK_DAYS: WeekDay[] = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']
const TIMEZONES = ['America/Bogota', 'America/Lima', 'America/Mexico_City', 'America/New_York', 'Europe/Madrid', 'UTC']

/** Reúne las preferencias operativas que pueden modificarse desde la aplicación. */
export function SettingsPage() {
  const { t } = useTranslation()
  const { portfolios, updateScheduledReport } = usePortfolio()
  const marketSchedule = useResource(marketDataApi.schedule, [], t('market.scheduleLoadError'))
  const reportSchedule = useResource(reportApi.schedule, [], t('settings.reportLoadError'))
  const aiSettings = useResource(() => reportApi.aiInfo(), [], t('settings.aiLoadError'))
  const recipients = useResource(reportApi.whatsAppRecipients, [], t('settings.whatsappLoadError'))
  const reset = useAction()
  // Durante el borrado de la sesión se pausa el sondeo para no mostrar un estado intermedio.
  const [whatsAppStatus, setWhatsAppStatus] = usePolling(reportApi.whatsAppStatus, 5000, !reset.busy)

  function resetWhatsAppSession() {
    if (!window.confirm(t('settings.whatsappResetConfirm'))) return
    setWhatsAppStatus(null)
    void reset.run(async () => setWhatsAppStatus(await reportApi.resetWhatsAppSession()), t('settings.whatsappResetError'))
  }

  return (
    <div className="settings-page page-enter">
      <PageHeading section="settings" />

      {reportSchedule.data && (
        <OperationalSummary
          schedule={reportSchedule.data}
          whatsAppStatus={whatsAppStatus}
          selectedPortfolios={portfolios.filter((portfolio) => portfolio.scheduledReportEnabled).length}
        />
      )}

      <SettingsSection id="report-settings-title" eyebrow="automationEyebrow" title="reportTitle" body="reportBody">
        <Loadable resource={reportSchedule} />
        <PortfolioReportSelection portfolios={portfolios} onUpdate={updateScheduledReport} />
        {reportSchedule.data && (
          <SchedulePanel
            schedule={reportSchedule.data}
            title={t('settings.reportScheduleTitle')}
            body={t('settings.reportScheduleBody')}
            timezoneEditable
            savedMessage={t('settings.reportSaved')}
            errorMessage={t('settings.reportSaveError')}
            onSave={reportApi.updateSchedule}
            onSaved={reportSchedule.setData}
          />
        )}
        <Loadable resource={aiSettings} />
        {aiSettings.data && <AiSettingsPanel settings={aiSettings.data} onSaved={aiSettings.setData} />}
        <AiGuidancePanel portfolios={portfolios} />
      </SettingsSection>

      <SettingsSection id="whatsapp-settings-title" eyebrow="deliveryEyebrow" title="whatsappTitle" body="whatsappBody">
        <div className="whatsapp-settings-card">
          <WhatsAppCardHeading title={t('reports.qrTitle')} help={t('settings.whatsappResetHelp')} status={whatsAppStatus} />
          <p role="status">{whatsAppStatus?.message}</p>
          {whatsAppStatus?.accountLabel && <p>{t('reports.connectedAccount', { account: whatsAppStatus.accountLabel })}</p>}
          {whatsAppStatus?.state === 'QR_REQUIRED' && whatsAppStatus.qrDataUrl && (
            <div className="whatsapp-qr">
              <img src={whatsAppStatus.qrDataUrl} alt={t('reports.qrAlt')} />
              <p>{t('reports.qrInstructions')}</p>
            </div>
          )}
          <button className="danger-button" type="button" onClick={resetWhatsAppSession} disabled={reset.busy || !whatsAppStatus || ['DISABLED', 'UNAVAILABLE', 'STARTING', 'AUTHENTICATING'].includes(whatsAppStatus.state)}>
            {reset.busy ? <LoaderCircle className="spin" size={16} /> : <Trash2 size={16} />}
            {t(reset.busy ? 'settings.whatsappResetting' : 'settings.whatsappReset')}
          </button>
          {reset.error && <ErrorState message={reset.error} />}
        </div>
        <Loadable resource={recipients} />
        {recipients.data && <WhatsAppRecipientsPanel recipients={recipients.data} status={whatsAppStatus} onChange={recipients.setData} />}
      </SettingsSection>

      <SettingsSection id="market-settings-title" eyebrow="automationEyebrow" title="marketTitle" body="marketBody">
        <Loadable resource={marketSchedule} />
        {marketSchedule.data && (
          <SchedulePanel
            schedule={marketSchedule.data}
            title={t('market.scheduleTitle')}
            body={t('market.scheduleBody')}
            savedMessage={t('market.scheduleSaved')}
            errorMessage={t('market.scheduleSaveError')}
            onSave={({ enabled, dayOfWeek, runTime }) => marketDataApi.updateSchedule({ enabled, dayOfWeek, runTime })}
            onSaved={marketSchedule.setData}
          />
        )}
      </SettingsSection>
    </div>
  )
}

/** Sección de configuración con su encabezado traducido desde `settings.*`. */
function SettingsSection({ id, eyebrow, title, body, children }: { id: string; eyebrow: string; title: string; body: string; children: ReactNode }) {
  const { t } = useTranslation()
  return (
    <section className="settings-section" aria-labelledby={id}>
      <header className="settings-section__heading">
        <span className="eyebrow">{t(`settings.${eyebrow}`)}</span>
        <h2 id={id}>{t(`settings.${title}`)}</h2>
        <p>{t(`settings.${body}`)}</p>
      </header>
      {children}
    </section>
  )
}

/** Muestra la carga o el error de una preferencia; el panel con datos lo pinta quien la usa. */
function Loadable({ resource }: { resource: { data: unknown; error: string | null } }) {
  const { t } = useTranslation()
  if (resource.error) return <ErrorState message={resource.error} />
  return resource.data ? null : <LoadingState label={t('settings.loading')} />
}

function CardIntro({ icon: Icon, title, body }: { icon: LucideIcon; title: string; body: string }) {
  return <div className="market-schedule-card__intro"><span><Icon size={20} /></span><div><h3>{title}</h3><p>{body}</p></div></div>
}

function WhatsAppCardHeading({ title, help, status }: { title: string; help: string; status: WhatsAppConnectionStatus | null }) {
  const { t } = useTranslation()
  return (
    <div className="whatsapp-settings-card__heading">
      <span><MessageCircleMore size={21} /></span>
      <div><h3>{title}</h3><p>{help}</p></div>
      <strong className={status?.ready ? 'is-ready' : ''}>{t(`reports.whatsappState.${status?.state ?? 'STARTING'}`)}</strong>
    </div>
  )
}

function OperationalSummary({
  schedule,
  whatsAppStatus,
  selectedPortfolios,
}: {
  schedule: PortfolioReportSchedule
  whatsAppStatus: WhatsAppConnectionStatus | null
  selectedPortfolios: number
}) {
  const { t } = useTranslation()
  const lastStatus = schedule.lastRunStatus ? t(`market.runStatus.${schedule.lastRunStatus}`) : t('settings.noRuns')
  return (
    <section className="settings-summary" aria-labelledby="settings-summary-title">
      <header><span className="eyebrow">{t('settings.statusEyebrow')}</span><h2 id="settings-summary-title">{t('settings.statusTitle')}</h2></header>
      <div className="settings-summary__grid">
        <article><Clock3 size={20} /><span>{t('settings.nextReport')}</span><strong>{schedule.nextRunAt ? formatDateTime(schedule.nextRunAt, schedule.timezone) : t('market.noNextRun')}</strong></article>
        <article><FileText size={20} /><span>{t('settings.lastResult')}</span><strong>{lastStatus}</strong><small>{schedule.lastRunMessage ?? t('settings.noRunsBody')}</small></article>
        <article><MessageCircleMore size={20} /><span>{t('settings.whatsappStatus')}</span><strong>{t(`reports.whatsappState.${whatsAppStatus?.state ?? 'STARTING'}`)}</strong><small>{whatsAppStatus?.message}</small></article>
        <article><BriefcaseBusiness size={20} /><span>{t('settings.selectedPortfolios')}</span><strong>{t('settings.portfolioCount', { count: selectedPortfolios })}</strong></article>
      </div>
      <div className="settings-summary__actions">
        <Link className="quiet-button" to="/mercado"><RefreshCw size={16} />{t('settings.updatePrices')}</Link>
        <Link className="quiet-button" to="/informes"><FileText size={16} />{t('settings.generateReport')}</Link>
      </div>
    </section>
  )
}

function PortfolioReportSelection({
  portfolios,
  onUpdate,
}: {
  portfolios: PortfolioDefinition[]
  onUpdate: (id: number, enabled: boolean) => Promise<PortfolioDefinition>
}) {
  const { t } = useTranslation()
  const [workingId, setWorkingId] = useState<number | null>(null)
  const toggle = useAction()

  function update(portfolio: PortfolioDefinition) {
    setWorkingId(portfolio.id)
    void toggle.run(() => onUpdate(portfolio.id, !portfolio.scheduledReportEnabled).then(() => undefined), t('settings.portfolioSaveError'))
      .finally(() => setWorkingId(null))
  }

  return (
    <div className="portfolio-report-settings">
      <CardIntro icon={BriefcaseBusiness} title={t('settings.portfoliosTitle')} body={t('settings.portfoliosBody')} />
      <div className="portfolio-report-settings__list">
        {portfolios.map((portfolio) => (
          <label className="schedule-switch" key={portfolio.id}>
            <input type="checkbox" checked={portfolio.scheduledReportEnabled} disabled={workingId === portfolio.id} onChange={() => update(portfolio)} />
            <span>{portfolio.name}</span>
          </label>
        ))}
      </div>
      {toggle.error && <strong className="settings-feedback" role="alert">{toggle.error}</strong>}
    </div>
  )
}

function WhatsAppRecipientsPanel({
  recipients,
  status,
  onChange,
}: {
  recipients: WhatsAppRecipient[]
  status: WhatsAppConnectionStatus | null
  onChange: (recipients: WhatsAppRecipient[]) => void
}) {
  const { t } = useTranslation()
  const [name, setName] = useState('')
  const [phoneNumber, setPhoneNumber] = useState('')
  const add = useAction()

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void add.run(async () => {
      const created = await reportApi.createWhatsAppRecipient({ name, phoneNumber, enabled: true })
      onChange(sortRecipients([...recipients, created]))
      setName('')
      setPhoneNumber('')
      return t('settings.whatsappCreated')
    }, t('settings.whatsappSaveError'))
  }

  return (
    <div className="whatsapp-settings-card">
      <WhatsAppCardHeading title={t('settings.whatsappRecipients')} help={t('settings.whatsappTestHelp')} status={status} />
      <form className="whatsapp-recipient-add" aria-label={t('settings.whatsappAdd')} onSubmit={submit}>
        <RecipientFields name={name} phoneNumber={phoneNumber} placeholder="573001234567" onName={setName} onPhoneNumber={setPhoneNumber} />
        <button className="secondary-button" type="submit" disabled={add.busy}>{add.busy ? <LoaderCircle className="spin" size={16} /> : <MessageCircleMore size={16} />}{t('settings.whatsappAdd')}</button>
      </form>
      {add.message && <strong className="settings-feedback">{add.message}</strong>}
      <div className="whatsapp-recipient-list">
        {!recipients.length && <p className="whatsapp-recipient-empty">{t('settings.whatsappEmpty')}</p>}
        {recipients.map((recipient) => (
          <WhatsAppRecipientRow
            key={recipient.id}
            recipient={recipient}
            ready={Boolean(status?.ready)}
            onUpdated={(updated) => onChange(sortRecipients(recipients.map((item) => item.id === updated.id ? updated : item)))}
            onDeleted={() => onChange(recipients.filter((item) => item.id !== recipient.id))}
          />
        ))}
      </div>
    </div>
  )
}

function RecipientFields({ name, phoneNumber, placeholder, onName, onPhoneNumber }: {
  name: string
  phoneNumber: string
  placeholder?: string
  onName: (value: string) => void
  onPhoneNumber: (value: string) => void
}) {
  const { t } = useTranslation()
  return <>
    <label><span>{t('settings.recipientName')}</span><input value={name} onChange={(event) => onName(event.target.value)} required maxLength={80} /></label>
    <label><span>{t('settings.recipientNumber')}</span><input type="tel" inputMode="tel" placeholder={placeholder} value={phoneNumber} onChange={(event) => onPhoneNumber(event.target.value)} required maxLength={30} /></label>
  </>
}

function WhatsAppRecipientRow({
  recipient,
  ready,
  onUpdated,
  onDeleted,
}: {
  recipient: WhatsAppRecipient
  ready: boolean
  onUpdated: (recipient: WhatsAppRecipient) => void
  onDeleted: () => void
}) {
  const { t } = useTranslation()
  const [name, setName] = useState(recipient.name)
  const [phoneNumber, setPhoneNumber] = useState(recipient.phoneNumber)
  const [enabled, setEnabled] = useState(recipient.enabled)
  const action = useAction()

  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void action.run(async () => {
      onUpdated(await reportApi.updateWhatsAppRecipient(recipient.id, { name, phoneNumber, enabled }))
      return t('settings.whatsappSaved')
    }, t('settings.whatsappSaveError'))
  }

  function test() {
    if (!window.confirm(t('settings.whatsappTestConfirm', { recipient: name }))) return
    void action.run(async () => {
      await reportApi.testWhatsAppRecipient(recipient.id)
      return t('settings.whatsappTestSent')
    }, t('settings.whatsappTestError'))
  }

  function remove() {
    if (!window.confirm(t('settings.whatsappDeleteConfirm', { recipient: name }))) return
    void action.run(async () => {
      await reportApi.deleteWhatsAppRecipient(recipient.id)
      onDeleted()
    }, t('settings.whatsappDeleteError'), { keep: true })
  }

  return (
    <form className="whatsapp-recipient-row" aria-label={recipient.name} onSubmit={save}>
      <RecipientFields name={name} phoneNumber={phoneNumber} onName={setName} onPhoneNumber={setPhoneNumber} />
      <label className="schedule-switch"><input type="checkbox" checked={enabled} onChange={(event) => setEnabled(event.target.checked)} /><span>{t(enabled ? 'settings.recipientEnabled' : 'settings.recipientDisabled')}</span></label>
      <div className="whatsapp-recipient-actions">
        <button className="quiet-button" type="submit" disabled={action.busy}><Save size={15} />{t('settings.recipientSave')}</button>
        <button className="quiet-button" type="button" disabled={action.busy || !ready || !enabled} onClick={test}><Send size={15} />{t('settings.recipientTest')}</button>
        <button className="danger-button" type="button" disabled={action.busy} onClick={remove} aria-label={t('settings.recipientDelete')}><Trash2 size={15} /></button>
      </div>
      {action.message && <strong className="settings-feedback">{action.message}</strong>}
    </form>
  )
}

function sortRecipients(recipients: WhatsAppRecipient[]) {
  return [...recipients].sort((left, right) => left.name.localeCompare(right.name))
}

function AiSettingsPanel({
  settings,
  onSaved,
}: {
  settings: PortfolioReportAiSettings
  onSaved: (settings: PortfolioReportAiSettings) => void
}) {
  const { t } = useTranslation()
  const [enabled, setEnabled] = useState(settings.enabled)
  const [model, setModel] = useState(settings.model)
  const [effort, setEffort] = useState(settings.effort)
  const action = useAction<'save' | 'refresh'>()
  const selectedModel = settings.models.find((option) => option.model === model)
  const efforts = selectedModel?.efforts.length ? selectedModel.efforts : [effort]
  const refreshing = action.pending === 'refresh'

  const refreshModels = () => action.run(async () => {
    const updated = await reportApi.aiInfo(true)
    if (updated.catalogAvailable) {
      onSaved({ ...settings, models: updated.models, catalogAvailable: true })
    }
    return t(updated.catalogAvailable ? 'settings.aiModelsUpdated' : 'settings.aiModelsUpdateError')
  }, t('settings.aiModelsUpdateError'), { key: 'refresh' })

  function selectModel(value: string) {
    const option = settings.models.find((candidate) => candidate.model === value)
    setModel(value)
    if (option && !option.efforts.includes(effort)) {
      setEffort(option.defaultEffort || option.efforts[0])
    }
  }

  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void action.run(async () => {
      onSaved(await reportApi.updateAiInfo({ enabled, model, effort }))
      return t('settings.aiSaved')
    }, t('settings.aiSaveError'), { key: 'save' })
  }

  return (
    <div className="market-schedule-card ai-settings-card">
      <CardIntro icon={Sparkles} title={t('settings.aiTitle')} body={t('settings.aiBody')} />
      <form aria-label={t('settings.aiTitle')} onSubmit={save}>
        <label className="schedule-switch"><input type="checkbox" checked={enabled} onChange={(event) => setEnabled(event.target.checked)} /><span>{t(enabled ? 'settings.aiEnabled' : 'settings.aiDisabled')}</span></label>
        <label><span>{t('settings.aiModel')}</span><select value={model} onChange={(event) => selectModel(event.target.value)} disabled={!enabled}>{!selectedModel && <option value={model}>{model}</option>}{settings.models.map((option) => <option key={option.model} value={option.model}>{option.name}</option>)}</select></label>
        <label><span>{t('settings.aiEffort')}</span><select value={effort} onChange={(event) => setEffort(event.target.value)} disabled={!enabled}>{!efforts.includes(effort) && <option value={effort}>{t(`settings.efforts.${effort}`)}</option>}{efforts.map((value) => <option key={value} value={value}>{t(`settings.efforts.${value}`)}</option>)}</select></label>
        <button className="secondary-button" type="submit" disabled={action.busy}>{action.pending === 'save' ? <LoaderCircle className="spin" size={16} /> : <Save size={16} />}{t('settings.aiSave')}</button>
      </form>
      <div className="market-schedule-card__status">
        <button className="quiet-button" type="button" onClick={refreshModels} disabled={action.busy}>
          {refreshing ? <LoaderCircle className="spin" size={16} /> : <RefreshCw size={16} />}
          {t(refreshing ? 'settings.aiModelsUpdating' : 'settings.aiModelsUpdate')}
        </button>
        <span>{t(settings.catalogAvailable ? 'settings.aiCatalogAvailable' : 'settings.aiCatalogUnavailable')}</span>
        {action.message && <strong role="status">{action.message}</strong>}
      </div>
    </div>
  )
}

interface ScheduleForm {
  enabled: boolean
  dayOfWeek: WeekDay
  runTime: string
  timezone: string
}

interface EditableSchedule extends ScheduleForm {
  nextRunAt: string | null
  lastRunAt: string | null
  lastRunStatus: string | null
}

/** Editor compartido por las dos automatizaciones semanales. */
function SchedulePanel<T extends EditableSchedule>({
  schedule,
  title,
  body,
  timezoneEditable = false,
  savedMessage,
  errorMessage,
  onSave,
  onSaved,
}: {
  schedule: T
  title: string
  body: string
  timezoneEditable?: boolean
  savedMessage: string
  errorMessage: string
  onSave: (schedule: ScheduleForm) => Promise<T>
  onSaved: (schedule: T) => void
}) {
  const { t } = useTranslation()
  const [enabled, setEnabled] = useState(schedule.enabled)
  const [dayOfWeek, setDayOfWeek] = useState<WeekDay>(schedule.dayOfWeek)
  const [runTime, setRunTime] = useState(schedule.runTime.slice(0, 5))
  const [timezone, setTimezone] = useState(schedule.timezone)
  const save = useAction()

  function saveSchedule(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void save.run(async () => {
      onSaved(await onSave({ enabled, dayOfWeek, runTime, timezone }))
      return savedMessage
    }, errorMessage)
  }

  return (
    <div className={`market-schedule-card${timezoneEditable ? ' report-settings-card' : ''}`}>
      <CardIntro icon={Clock3} title={title} body={body} />
      <form onSubmit={saveSchedule}>
        <label className="schedule-switch"><input type="checkbox" checked={enabled} onChange={(event) => setEnabled(event.target.checked)} /><span>{t(enabled ? 'market.scheduleEnabled' : 'market.scheduleDisabled')}</span></label>
        <label><span>{t('market.scheduleDay')}</span><select value={dayOfWeek} onChange={(event) => setDayOfWeek(event.target.value as WeekDay)}>{WEEK_DAYS.map((day) => <option key={day} value={day}>{t(`market.days.${day}`)}</option>)}</select></label>
        <label><span>{t('market.scheduleTime')}</span><input type="time" value={runTime} onChange={(event) => setRunTime(event.target.value)} required /></label>
        {timezoneEditable && <label className="schedule-timezone"><span>{t('settings.timezone')}</span><input list="report-timezones" value={timezone} onChange={(event) => setTimezone(event.target.value)} required /><datalist id="report-timezones">{TIMEZONES.map((zone) => <option key={zone} value={zone} />)}</datalist></label>}
        <button className="secondary-button" type="submit" disabled={save.busy}>{save.busy ? <LoaderCircle className="spin" size={16} /> : <Save size={16} />}{t('market.saveSchedule')}</button>
      </form>
      <div className="market-schedule-card__status">
        <span>{t('market.scheduleTimezone', { timezone: schedule.timezone })}</span>
        <span>{schedule.nextRunAt ? t('market.nextRun', { date: formatDateTime(schedule.nextRunAt, schedule.timezone) }) : t('market.noNextRun')}</span>
        {schedule.lastRunAt && <span>{t('market.lastRun', { date: formatDateTime(schedule.lastRunAt, schedule.timezone), status: t(`market.runStatus.${schedule.lastRunStatus}`) })}</span>}
        {save.message && <strong>{save.message}</strong>}
      </div>
    </div>
  )
}
