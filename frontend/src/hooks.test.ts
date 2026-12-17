import { act, renderHook, waitFor } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { ApiRequestError } from './auth/api'
import { useAction, useResource } from './hooks'

const fail = (message: string) => Promise.reject(new ApiRequestError(message, 400))

/** Cada modo reproduce cómo trataba el error y los datos el efecto original de su pantalla. */
describe('useResource', () => {
  it('reset: vacía los datos al cambiar de dependencia pero conserva el error anterior', async () => {
    let next: () => Promise<string> = () => fail('falló')
    const { result, rerender } = renderHook(({ id }) => useResource(() => next(), [id], 'respaldo', { mode: 'reset' }), { initialProps: { id: 1 } })
    await waitFor(() => expect(result.current.error).toBe('falló'))
    let release!: (value: string) => void
    next = () => new Promise((resolve) => { release = resolve })
    rerender({ id: 2 })
    expect(result.current.data).toBeNull()
    expect(result.current.error).toBe('falló')
    await act(async () => release('datos'))
    expect(result.current.data).toBe('datos')
    expect(result.current.error).toBe('falló')
  })

  it('keep: limpia el error al empezar y conserva los datos mientras recarga', async () => {
    let next: () => Promise<string> = () => Promise.resolve('uno')
    const { result, rerender } = renderHook(({ id }) => useResource(() => next(), [id], 'respaldo'), { initialProps: { id: 1 } })
    await waitFor(() => expect(result.current.data).toBe('uno'))
    act(() => result.current.setError('acción fallida'))
    next = () => new Promise(() => undefined)
    rerender({ id: 2 })
    expect(result.current.error).toBeNull()
    expect(result.current.data).toBe('uno')
  })

  it('reload: conserva el error hasta que una consulta termina bien', async () => {
    let next: () => Promise<string> = () => fail('caído')
    const { result } = renderHook(() => useResource(() => next(), [], 'respaldo', { mode: 'reload' }))
    await waitFor(() => expect(result.current.error).toBe('caído'))
    expect(result.current.settled).toBe(true)
    let release!: (value: string) => void
    next = () => new Promise((resolve) => { release = resolve })
    let reloading!: Promise<void>
    act(() => { reloading = result.current.reload() })
    expect(result.current.error).toBe('caído')
    await act(async () => { release('ok'); await reloading })
    expect(result.current.error).toBeNull()
    expect(result.current.data).toBe('ok')
  })
})

describe('useAction', () => {
  it('escribe en el error compartido y lo limpia al iniciar otra acción', async () => {
    const { result } = renderHook(() => {
      const resource = useResource(() => Promise.resolve('x'), [], 'respaldo')
      return { resource, action: useAction(resource.setError) }
    })
    await act(async () => result.current.action.run(() => fail('no se pudo'), 'respaldo'))
    expect(result.current.resource.error).toBe('no se pudo')
    await act(async () => result.current.action.run(async () => 'listo', 'respaldo'))
    expect(result.current.resource.error).toBeNull()
    expect(result.current.action.notice).toBe('listo')
  })

  it('keep conserva el mensaje previo mientras corre la acción', async () => {
    const { result } = renderHook(() => useAction())
    await act(async () => result.current.run(() => fail('primero'), 'respaldo'))
    let release!: () => void
    act(() => { void result.current.run(() => new Promise<void>((resolve) => { release = resolve }), 'respaldo', { keep: true }) })
    expect(result.current.message).toBe('primero')
    expect(result.current.busy).toBe(true)
    await act(async () => release())
    expect(result.current.busy).toBe(false)
  })
})
