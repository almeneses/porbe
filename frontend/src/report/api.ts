import { apiRequest, apiSend } from '../auth/api'
import type { WeekDay } from '../market/api'

/** Informe persistido y formatos disponibles para descarga. */
export interface PortfolioReport {
  id: number
  portfolioId: number
  portfolioName: string
  from: string
  to: string
  valuationDate: string
  baseCurrency: string
  triggerType: 'MANUAL' | 'SCHEDULED'
  status: 'GENERATING' | 'READY' | 'FAILED'
  generatedBy: string
  valuationComplete: boolean
  provisionalPrices: number
  imageSize: number
  pdfSize: number
  deliveryStatus: 'NOT_CONFIGURED' | 'PENDING' | 'SENT' | 'FAILED'
  deliveryMessage: string | null
  errorMessage: string | null
  generatedAt: string | null
  createdAt: string
}

/** Programación semanal persistida del informe. */
export interface PortfolioReportSchedule {
  enabled: boolean
  dayOfWeek: WeekDay
  runTime: string
  timezone: string
  nextRunAt: string | null
  lastRunAt: string | null
  lastRunStatus: 'RUNNING' | 'SUCCESS' | 'PARTIAL' | 'FAILED' | null
  lastRunMessage: string | null
  updatedBy: string
  updatedAt: string
  deliveryConfigured: boolean
  deliveryChannel: string
}

export interface PortfolioReportAiModelOption {
  model: string
  name: string
  defaultEffort: string
  efforts: string[]
}

/** Configuración persistida del comentario generado con IA. */
export interface PortfolioReportAiSettings {
  enabled: boolean
  model: string
  effort: string
  catalogAvailable: boolean
  models: PortfolioReportAiModelOption[]
}

/** Estado de la sesión administrada por whatsapp-web.js en el contenedor Node. */
export interface WhatsAppConnectionStatus {
  state: 'DISABLED' | 'STARTING' | 'QR_REQUIRED' | 'AUTHENTICATING' | 'READY' | 'AUTH_FAILURE' | 'DISCONNECTED' | 'FAILED' | 'UNAVAILABLE'
  ready: boolean
  qrDataUrl: string | null
  accountLabel: string | null
  message: string
  updatedAt: string | null
}

export interface WhatsAppRecipient {
  id: number
  name: string
  phoneNumber: string
  enabled: boolean
  updatedBy: string
  updatedAt: string
}

export interface PortfolioReportAiGuidance {
  text: string
  status: 'NONE' | 'PENDING' | 'USED'
  revision: number
  updatedAt: string | null
}

type RecipientInput = Pick<WhatsAppRecipient, 'name' | 'phoneNumber' | 'enabled'>
const guidancePath = (portfolioId: number) => `/api/reports/ai-guidance?portfolioId=${portfolioId}`

export const reportApi = {
  aiGuidance: (portfolioId: number) => apiRequest<PortfolioReportAiGuidance>(guidancePath(portfolioId)),
  saveAiGuidance: (portfolioId: number, text: string) => apiSend<PortfolioReportAiGuidance>('PUT', guidancePath(portfolioId), { text }),
  cancelAiGuidance: (portfolioId: number) => apiSend<PortfolioReportAiGuidance>('DELETE', guidancePath(portfolioId)),
  list: (portfolioId: number) => apiRequest<PortfolioReport[]>(`/api/reports?portfolioId=${portfolioId}`),
  schedule: () => apiRequest<PortfolioReportSchedule>('/api/reports/schedule'),
  updateSchedule: (schedule: Pick<PortfolioReportSchedule, 'enabled' | 'dayOfWeek' | 'runTime' | 'timezone'>) =>
    apiSend<PortfolioReportSchedule>('PUT', '/api/reports/schedule', schedule),
  aiInfo: (refresh = false) => apiRequest<PortfolioReportAiSettings>(`/api/reports/ai-info${refresh ? '?refresh=true' : ''}`),
  updateAiInfo: (settings: Pick<PortfolioReportAiSettings, 'enabled' | 'model' | 'effort'>) =>
    apiSend<PortfolioReportAiSettings>('PUT', '/api/reports/ai-info', settings),
  whatsAppStatus: () => apiRequest<WhatsAppConnectionStatus>('/api/reports/whatsapp/status'),
  resetWhatsAppSession: () => apiSend<WhatsAppConnectionStatus>('DELETE', '/api/reports/whatsapp/session'),
  whatsAppRecipients: () => apiRequest<WhatsAppRecipient[]>('/api/reports/whatsapp/recipients'),
  createWhatsAppRecipient: (recipient: RecipientInput) => apiSend<WhatsAppRecipient>('POST', '/api/reports/whatsapp/recipients', recipient),
  updateWhatsAppRecipient: (id: number, recipient: RecipientInput) =>
    apiSend<WhatsAppRecipient>('PUT', `/api/reports/whatsapp/recipients/${id}`, recipient),
  deleteWhatsAppRecipient: (id: number) => apiSend<void>('DELETE', `/api/reports/whatsapp/recipients/${id}`),
  testWhatsAppRecipient: (id: number) => apiSend<PortfolioReport>('POST', `/api/reports/whatsapp/recipients/${id}/test`),
  generate: (portfolioId: number, from: string, to: string) => apiSend<PortfolioReport>('POST', '/api/reports', { portfolioId, from, to }),
  imageUrl: (id: number, download = false) => `/api/reports/${id}/image${download ? '?download=true' : ''}`,
  pdfUrl: (id: number) => `/api/reports/${id}/pdf`,
  sendByWhatsApp: (id: number, recipientId: number) => apiSend<PortfolioReport>('POST', `/api/reports/${id}/whatsapp`, { recipientId }),
}
