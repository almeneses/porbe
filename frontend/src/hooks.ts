import { useCallback, useEffect, useRef, useState } from 'react'
import type { DependencyList } from 'react'
import { errorMessage } from './auth/api'

/**
 * Cómo trata cada pantalla una nueva consulta, igual que sus efectos originales:
 * - `keep`: limpia el error al empezar, conserva los datos e ignora respuestas obsoletas.
 * - `reset`: vacía los datos al empezar, conserva el error e ignora respuestas obsoletas.
 * - `reload`: conserva datos y error hasta que la consulta termina; el éxito limpia el error.
 */
type ResourceMode = 'keep' | 'reset' | 'reload'

/** Carga un recurso remoto cuando cambian sus dependencias y guarda el mensaje de error listo para mostrar. */
export function useResource<T>(
  load: () => Promise<T>,
  deps: DependencyList,
  fallbackError: string,
  { mode = 'keep', onData }: { mode?: ResourceMode; onData?: (data: T) => void } = {},
) {
  const [data, setData] = useState<T | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [settled, setSettled] = useState(false)
  const [version, setVersion] = useState(0)
  const latest = useRef({ load, onData, fallbackError })
  latest.current = { load, onData, fallbackError }

  const fetchData = useCallback(async (isActive: () => boolean) => {
    const { load: current, onData: notify, fallbackError: fallback } = latest.current
    try {
      const value = await current()
      if (!isActive()) return
      setData(value)
      notify?.(value)
      if (mode === 'reload') setError(null)
    } catch (cause) {
      if (isActive()) setError(errorMessage(cause, fallback))
    } finally {
      if (isActive()) setSettled(true)
    }
  }, [mode])

  useEffect(() => {
    if (mode === 'reload') {
      void fetchData(() => true)
      return
    }
    let active = true
    if (mode === 'reset') setData(null)
    else setError(null)
    void fetchData(() => active)
    return () => { active = false }
    // Las dependencias las declara quien usa el hook, igual que en useEffect.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, version])

  /** En `reload` consulta de inmediato y espera el resultado; en los demás modos repite el efecto. */
  const reload = useCallback(async () => {
    if (mode === 'reload') await fetchData(() => true)
    else setVersion((current) => current + 1)
  }, [fetchData, mode])

  return { data, setData, error, setError, settled, reload }
}

/**
 * Ejecuta acciones asíncronas de un formulario o fila: marca cuál está en curso y guarda el
 * mensaje de éxito o el error del backend (o el texto de respaldo). Con `setSharedError` el error
 * se escribe en el mismo espacio que el de la carga de la pantalla, como hacían las páginas.
 */
export function useAction<K extends string = 'run'>(setSharedError?: (error: string | null) => void) {
  const [pending, setPending] = useState<K | null>(null)
  const [ownError, setOwnError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const setError = setSharedError ?? setOwnError

  /** `keep` conserva los mensajes previos mientras corre la acción. */
  async function run(task: () => Promise<string | void>, fallbackError: string, { key = 'run' as K, keep = false } = {}) {
    setPending(key)
    if (!keep) {
      setError(null)
      setNotice(null)
    }
    try {
      const success = await task()
      if (success) setNotice(success)
    } catch (cause) {
      setError(errorMessage(cause, fallbackError))
    } finally {
      setPending(null)
    }
  }

  const clear = () => {
    setError(null)
    setNotice(null)
  }

  return { pending, busy: pending !== null, error: ownError, notice, setNotice, message: ownError ?? notice, run, clear }
}

/** Consulta un estado de inmediato y luego cada `intervalMs` mientras `enabled` sea verdadero. */
export function usePolling<T>(load: () => Promise<T>, intervalMs: number, enabled = true, immediate = true) {
  const [value, setValue] = useState<T | null>(null)
  const loader = useRef(load)
  loader.current = load

  useEffect(() => {
    if (!enabled) return
    let active = true
    const refresh = () => {
      void loader.current().then((next) => { if (active) setValue(next) }).catch(() => undefined)
    }
    if (immediate) refresh()
    const timer = window.setInterval(refresh, intervalMs)
    return () => {
      active = false
      window.clearInterval(timer)
    }
  }, [enabled, immediate, intervalMs])

  return [value, setValue] as const
}
