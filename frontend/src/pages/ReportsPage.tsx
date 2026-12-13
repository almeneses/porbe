import {
  AlertCircle,
  CalendarRange,
  CheckCircle2,
  Clock3,
  Download,
  FileImage,
  FileText,
  LoaderCircle,
  MessageCircleMore,
  QrCode,
  Send,
  Sparkles,
} from 'lucide-react'
import { useMemo, useState } from 'react'
import type { FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { ErrorAlert, LoadingState, PageHeading } from '../components/ui'
import { useAction, usePolling, useResource } from '../hooks'
import { reportApi } from '../report/api'
import type { PortfolioReport, PortfolioReportSchedule, WhatsAppConnectionStatus, WhatsAppRecipient } from '../report/api'
import { formatDate, formatDateTime, formatTime } from '../utils/formatters'
import { usePortfolio } from '../portfolio/PortfolioProvider'

/** Genera, previsualiza y conserva los informes periódicos del portafolio. */
export function ReportsPage() {
  const { t } = useTranslation()
  const { activePortfolio } = usePortfolio()
  const initialRange = useMemo(defaultReportRange, [])
  const [from, setFrom] = useState(initialRange.from)
  const [to, setTo] = useState(initialRange.to)
  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [recipientId, setRecipientId] = useState<number | null>(null)
  // El estado de WhatsApp llega con la carga inicial y luego se refresca cada 5 segundos.
  const [whatsAppStatus, setWhatsAppStatus] = usePolling(reportApi.whatsAppStatus, 5000, true, false)
  const workspace = useResource(async () => {
    const [reports, schedule, connection, aiInfo, configuredRecipients] = await Promise.all([
      reportApi.list(activePortfolio.id),
      reportApi.schedule(),
      reportApi.whatsAppStatus(),
      reportApi.aiInfo(),
      reportApi.whatsAppRecipients(),
    ])
    const recipients = configuredRecipients.filter((recipient) => recipient.enabled)
    setWhatsAppStatus(connection)
    setRecipientId((current) => recipients.some((recipient) => recipient.id === current) ? current : recipients[0]?.id ?? null)
    setSelectedId(reports.find((item) => item.status === 'READY')?.id ?? null)
    return { reports, schedule, aiInfo, recipients }
  }, [activePortfolio.id], t('reports.loadError'), { mode: 'reload' })
  // Generar y enviar escriben su error en el mismo aviso que la carga; solo el envío deja confirmación.
  const generation = useAction(workspace.setError)
  const delivery = useAction(workspace.setError)
  const { reports = [], schedule = null, aiInfo = null, recipients = [] } = workspace.data ?? {}
  const { error } = workspace
  const selected = reports.find((report) => report.id === selectedId) ?? null

  function generate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void generation.run(async () => {
      const generated = await reportApi.generate(activePortfolio.id, from, to)
      setSelectedId(generated.id)
      delivery.setNotice(null)
      await workspace.reload()
    }, t('reports.generateError'))
  }

  /** El diálogo del navegador evita envíos accidentales mientras el botón sea temporal. */
  function sendByWhatsApp() {
    const recipient = recipients.find((item) => item.id === recipientId)
    if (!selected || !recipient) return
    if (!window.confirm(t('reports.sendConfirm', { recipient: `${recipient.name} (${recipient.phoneNumber})` }))) return
    void delivery.run(async () => {
      const delivered = await reportApi.sendByWhatsApp(selected.id, recipient.id)
      workspace.setData((current) => current && { ...current, reports: current.reports.map((report) => report.id === delivered.id ? delivered : report) })
      return t('reports.sendSuccess')
    }, t('reports.sendError'))
  }

  const generating = generation.busy
  return (
    <div className="reports-page page-enter">
      <PageHeading section="reports" className="reports-heading">
        {schedule && <div className="system-pill"><span />{t(schedule.enabled ? 'reports.scheduleActive' : 'reports.scheduleInactive')}</div>}
      </PageHeading>

      {error && <ErrorAlert message={error} />}
      {delivery.notice && <div className="inline-alert inline-alert--success"><CheckCircle2 size={19} /><strong>{delivery.notice}</strong></div>}

      <section className="report-builder-card">
        <div className="report-builder-card__intro">
          <span><Sparkles size={23} /></span>
          <div><h2>{t('reports.builderTitle')}</h2><p>{t('reports.builderBody')}</p></div>
        </div>
        <form onSubmit={generate}>
          <label><span>{t('reports.from')}</span><input type="date" value={from} max={to} onChange={(event) => setFrom(event.target.value)} required /></label>
          <label><span>{t('reports.to')}</span><input type="date" value={to} min={from} max={dateInput(new Date())} onChange={(event) => setTo(event.target.value)} required /></label>
          <button className="secondary-button" type="submit" disabled={generating}>
            {generating ? <LoaderCircle className="spin" size={17} /> : <FileImage size={17} />}
            {t(generating ? 'reports.generating' : 'reports.generate')}
          </button>
        </form>
        <small>{t('reports.notesHidden')}</small>
        <small>{aiInfo && t(aiInfo.enabled ? 'reports.aiInfo' : 'reports.aiDisabled', { model: aiInfo.model, effort: aiInfo.effort })}</small>
      </section>

      {!workspace.settled ? (
        <LoadingState label={t('reports.loading')} size={26} />
      ) : (
        <>
          <div className="report-workspace">
            <ReportPreview
              report={selected}
              whatsAppStatus={whatsAppStatus}
              recipients={recipients}
              recipientId={recipientId}
              sending={delivery.busy}
              onRecipientChange={setRecipientId}
              onSend={sendByWhatsApp}
            />
            <ReportScheduleCard schedule={schedule} whatsAppStatus={whatsAppStatus} />
          </div>
          <ReportHistory reports={reports} selectedId={selectedId} onSelect={setSelectedId} />
        </>
      )}
    </div>
  )
}

interface ReportPreviewProps {
  report: PortfolioReport | null
  whatsAppStatus: WhatsAppConnectionStatus | null
  recipients: WhatsAppRecipient[]
  recipientId: number | null
  sending: boolean
  onRecipientChange: (value: number) => void
  onSend: () => void
}

function ReportPreview({ report, whatsAppStatus, recipients, recipientId, sending, onRecipientChange, onSend }: ReportPreviewProps) {
  const { t } = useTranslation()
  if (!report) {
    return <section className="report-preview-card report-preview-card--empty"><span><FileImage size={28} /></span><h2>{t('reports.emptyPreviewTitle')}</h2><p>{t('reports.emptyPreviewBody')}</p></section>
  }
  return (
    <section className="report-preview-card">
      <header>
        <div><span className="eyebrow">{t('reports.previewEyebrow')}</span><h2>{t('reports.previewTitle')}</h2><p><strong>{report.portfolioName}</strong> · {formatDate(report.from)} - {formatDate(report.to)}</p></div>
        <div className="report-downloads">
          <a className="quiet-button" href={reportApi.imageUrl(report.id, true)} download><Download size={16} /> PNG</a>
          <a className="secondary-button" href={reportApi.pdfUrl(report.id)} download><FileText size={16} /> PDF</a>
        </div>
      </header>
      {!report.valuationComplete && <div className="report-warning"><AlertCircle size={16} /><span>{t('reports.partialReport')}</span></div>}
      <div className="report-send-panel">
        <div>
          <label htmlFor="whatsapp-recipient">{t('reports.recipient')}</label>
          <p>{t(whatsAppStatus?.ready ? 'reports.recipientReadyHelp' : 'reports.recipientWaitingHelp')}</p>
        </div>
        <select
          id="whatsapp-recipient"
          value={recipientId ?? ''}
          disabled={!recipients.length}
          onChange={(event) => onRecipientChange(Number(event.target.value))}
        >
          {!recipients.length && <option value="">{t('reports.noRecipients')}</option>}
          {recipients.map((recipient) => <option key={recipient.id} value={recipient.id}>{recipient.name} · {recipient.phoneNumber}</option>)}
        </select>
        <button
          className="whatsapp-send-button"
          type="button"
          disabled={!whatsAppStatus?.ready || sending || recipientId === null}
          onClick={onSend}
        >
          {sending ? <LoaderCircle className="spin" size={18} /> : <Send size={18} />}
          {t(sending ? 'reports.sending' : 'reports.sendWhatsApp')}
        </button>
      </div>
      <div className="report-image-frame"><img src={reportApi.imageUrl(report.id)} alt={t('reports.previewAlt', { from: formatDate(report.from), to: formatDate(report.to) })} /></div>
    </section>
  )
}

function ReportScheduleCard({ schedule, whatsAppStatus }: { schedule: PortfolioReportSchedule | null; whatsAppStatus: WhatsAppConnectionStatus | null }) {
  const { t } = useTranslation()
  return (
    <aside className="report-schedule-panel">
      <span className="report-schedule-panel__icon"><Clock3 size={22} /></span>
      <span className="eyebrow">{t('reports.automationEyebrow')}</span>
      <h2>{t('reports.automationTitle')}</h2>
      <p>{t('reports.automationBody')}</p>
      <dl>
        <div><dt>{t('reports.schedule')}</dt><dd>{schedule ? t('reports.scheduleValue', { day: t(`market.days.${schedule.dayOfWeek}`), time: formatTime(schedule.runTime) }) : '—'}</dd></div>
        <div><dt>{t('reports.timezone')}</dt><dd>{schedule?.timezone ?? 'America/Bogota'}</dd></div>
        <div><dt>{t('reports.nextRun')}</dt><dd>{schedule?.nextRunAt ? formatDateTime(schedule.nextRunAt, schedule.timezone) : '—'}</dd></div>
      </dl>
      <div className="report-delivery-state">
        <MessageCircleMore size={19} />
        <div>
          <strong>{t(`reports.whatsappState.${whatsAppStatus?.state ?? 'STARTING'}`)}</strong>
          <span>{whatsAppStatus?.message ?? t('reports.whatsappStartingBody')}</span>
          {whatsAppStatus?.accountLabel && <small>{t('reports.connectedAccount', { account: whatsAppStatus.accountLabel })}</small>}
        </div>
      </div>
      {whatsAppStatus?.state === 'QR_REQUIRED' && whatsAppStatus.qrDataUrl && (
        <div className="whatsapp-qr">
          <div className="whatsapp-qr__heading"><QrCode size={18} /><strong>{t('reports.qrTitle')}</strong></div>
          <img src={whatsAppStatus.qrDataUrl} alt={t('reports.qrAlt')} />
          <p>{t('reports.qrInstructions')}</p>
        </div>
      )}
      <p className="whatsapp-disclaimer">{t('reports.whatsappDisclaimer')}</p>
    </aside>
  )
}

interface ReportItemProps {
  report: PortfolioReport
  selected: boolean
  onSelect: (id: number) => void
}

function ReportHistory({ reports, selectedId, onSelect }: { reports: PortfolioReport[]; selectedId: number | null; onSelect: (id: number) => void }) {
  const { t } = useTranslation()
  return (
    <section className="report-history-section">
      <header className="history-section-heading"><div><span className="eyebrow">{t('reports.historyEyebrow')}</span><h2>{t('reports.historyTitle')}</h2><p>{t('reports.historyBody')}</p></div><CalendarRange size={23} /></header>
      {reports.length === 0 ? <div className="report-history-empty">{t('reports.noReports')}</div> : (
        <>
          <div className="report-history-table-wrap scrollable-table"><table className="report-history-table"><thead><tr><th>{t('reports.period')}</th><th>{t('reports.origin')}</th><th>{t('reports.generatedAt')}</th><th>{t('reports.valuation')}</th><th>{t('reports.delivery')}</th><th>{t('reports.actions')}</th></tr></thead><tbody>{reports.map((report) => <ReportHistoryRow key={report.id} report={report} selected={selectedId === report.id} onSelect={onSelect} />)}</tbody></table></div>
          <div className="report-history-cards">{reports.map((report) => <ReportHistoryCard key={report.id} report={report} selected={selectedId === report.id} onSelect={onSelect} />)}</div>
        </>
      )}
    </section>
  )
}

function ReportHistoryRow({ report, selected, onSelect }: ReportItemProps) {
  const { t } = useTranslation()
  return <tr className={selected ? 'is-selected' : ''}><td><strong>{formatDate(report.from)} - {formatDate(report.to)}</strong><small>{report.portfolioName}</small></td><td>{t(`reports.trigger.${report.triggerType}`)}</td><td>{report.generatedAt ? formatDateTime(report.generatedAt) : '—'}</td><td><ReportStatus report={report} /></td><td>{t(`reports.deliveryStatus.${report.deliveryStatus}`)}</td><td><button className="table-view-action" type="button" onClick={() => onSelect(report.id)}><FileImage size={15} />{t('reports.view')}</button></td></tr>
}

function ReportHistoryCard({ report, selected, onSelect }: ReportItemProps) {
  const { t } = useTranslation()
  return <article className={`report-history-card${selected ? ' is-selected' : ''}`}><div><strong>{formatDate(report.from)} - {formatDate(report.to)}</strong><span>{t(`reports.trigger.${report.triggerType}`)}</span></div><ReportStatus report={report} /><button type="button" onClick={() => onSelect(report.id)}>{t('reports.view')}</button></article>
}

function ReportStatus({ report }: { report: PortfolioReport }) {
  const { t } = useTranslation()
  const complete = report.status === 'READY' && report.valuationComplete
  return <span className={`report-status report-status--${complete ? 'complete' : report.status.toLowerCase()}`}>{complete ? <CheckCircle2 size={13} /> : <AlertCircle size={13} />}{t(complete ? 'reports.complete' : report.status === 'FAILED' ? 'reports.failed' : 'reports.partial')}</span>
}

function defaultReportRange() {
  const today = new Date()
  const friday = new Date(today)
  const daysSinceFriday = (today.getDay() + 2) % 7
  friday.setDate(today.getDate() - daysSinceFriday)
  const monday = new Date(friday)
  monday.setDate(friday.getDate() - 4)
  return { from: dateInput(monday), to: dateInput(friday) }
}

function dateInput(value: Date) {
  const year = value.getFullYear()
  const month = String(value.getMonth() + 1).padStart(2, '0')
  const day = String(value.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}
