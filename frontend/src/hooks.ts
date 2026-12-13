import { useCallback, useEffect, useRef, useState } from 'react'
import type { DependencyList } from 'react'
import { errorMessage } from './auth/api'

/**
 * Carga un recurso remoto cuando cambian sus dependencias y descarta respuestas obsoletas.
 * `reset` vacía los datos al cambiar de dependencias; sin él se conservan mientras recarga.
 */
export function useResource<T>(load: () => Promise<T>, deps: DependencyList, fallbackError: string, reset = false) {
  const [data, setData] = useState<T | null>(null)
  const [failure, setFailure] = useState<{ cause: unknown } | null>(null)
  const loader = useRef(load)
  loader.current = load

  useEffect(() => {
    let active = true
    setFailure(null)
    if (reset) setData(null)
    loader.current()
      .then((value) => { if (active) setData(value) })
      .catch((cause: unknown) => { if (active) setFailure({ cause }) })
    return () => { active = false }
    // Las dependencias las declara quien usa el hook, igual que en useEffect.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps)

  /** Vuelve a consultar sin vaciar la pantalla; la promesa termina cuando hay datos o error. */
  const reload = useCallback(async () => {
    setFailure(null)
    try {
      setData(await loader.current())
    } catch (cause) {
      setFailure({ cause })
    }
  }, [])

  const error = failure ? errorMessage(failure.cause, fallbackError) : null
  return { data, setData, error, reload }
}

/**
 * Ejecuta acciones asíncronas de un formulario o fila: marca cuál está en curso y guarda el
 * mensaje de éxito o el error del backend (o el texto de respaldo) para mostrarlo.
 */
export function useAction<K extends string = 'run'>() {
  const [pending, setPending] = useState<K | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  async function run(task: () => Promise<string | void>, fallbackError: string, key = 'run' as K) {
    setPending(key)
    setError(null)
    setNotice(null)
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

  return { pending, busy: pending !== null, error, notice, message: error ?? notice, run, clear }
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
