/** Usuario y roles informados por la sesión del backend. */
export interface AuthenticatedUser {
  username: string
  roles: string[]
}

interface CsrfResponse {
  token: string
  headerName: string
}

interface ApiError {
  code: string
  message: string
}

let csrf: CsrfResponse | null = null

async function loadCsrf(): Promise<CsrfResponse> {
  const response = await fetch('/api/auth/csrf', { credentials: 'include' })
  if (!response.ok) {
    throw new Error('No fue posible preparar una conexión segura.')
  }
  csrf = (await response.json()) as CsrfResponse
  return csrf
}

/**
 * Centraliza las llamadas HTTP, adjunta CSRF en escrituras y normaliza los
 * errores del backend para que las pantallas no repitan esa lógica.
 */
async function apiRequest<T>(path: string, options: RequestInit = {}): Promise<T> {
  const method = options.method?.toUpperCase() ?? 'GET'
  const headers = new Headers(options.headers)

  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    const currentCsrf = csrf ?? (await loadCsrf())
    headers.set(currentCsrf.headerName, currentCsrf.token)
  }

  if (options.body && !(options.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }

  const response = await fetch(path, {
    ...options,
    headers,
    credentials: 'include',
  })

  if (!response.ok) {
    const fallback = 'Ocurrió un problema. Intenta nuevamente.'
    let message = fallback
    let payload: unknown
    try {
      const error = (await response.json()) as ApiError
      payload = error
      message = error.message || fallback
    } catch {
      message = fallback
    }
    throw new ApiRequestError(message, response.status, payload)
  }

  if (response.status === 204) {
    return undefined as T
  }

  return (await response.json()) as T
}

/** Escritura con cuerpo JSON opcional; un `FormData` se envía tal cual para subir archivos. */
function apiSend<T>(method: 'POST' | 'PUT' | 'DELETE', path: string, body?: unknown): Promise<T> {
  if (body === undefined) return apiRequest<T>(path, { method })
  return apiRequest<T>(path, { method, body: body instanceof FormData ? body : JSON.stringify(body) })
}

/** Error HTTP tipado que conserva el estado y la respuesta estructurada. */
export class ApiRequestError extends Error {
  constructor(message: string, readonly status: number, readonly payload?: unknown) {
    super(message)
  }
}

/** Mensaje para el usuario: el del backend si lo hay, o el texto de respaldo de la pantalla. */
export function errorMessage(error: unknown, fallback: string) {
  return error instanceof ApiRequestError ? error.message : fallback
}

/** Construye `?clave=valor` omitiendo los parámetros vacíos, en el orden recibido. */
export function queryString(params: Record<string, string | number | boolean | null | undefined>) {
  const query = new URLSearchParams()
  Object.entries(params).forEach(([key, value]) => {
    if (value !== '' && value != null) query.set(key, String(value))
  })
  return query.size > 0 ? `?${query.toString()}` : ''
}

export { apiRequest, apiSend }

/** Operaciones remotas relacionadas con la sesión de usuario. */
export const authApi = {
  prepare: loadCsrf,
  me: () => apiRequest<AuthenticatedUser>('/api/auth/me'),
  login: (username: string, password: string) => apiSend<AuthenticatedUser>('POST', '/api/auth/login', { username, password }),
  logout: async () => {
    await apiSend<void>('POST', '/api/auth/logout')
    csrf = null
    await loadCsrf()
  },
}
