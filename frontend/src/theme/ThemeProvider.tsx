/* eslint-disable react-refresh/only-export-components */
import { createContext, useContext, useEffect, useMemo, useState } from 'react'
import type { PropsWithChildren } from 'react'

type Theme = 'light' | 'dark'

interface ThemeContextValue {
  resolvedTheme: Theme
  toggle: () => void
}

const STORAGE_KEY = 'porbe-theme'
const ThemeContext = createContext<ThemeContextValue | null>(null)

/** Preferencia guardada; sin una elección explícita se delega al sistema operativo. */
function getInitialPreference(): Theme | 'system' {
  try {
    const saved = window.localStorage.getItem(STORAGE_KEY)
    return saved === 'light' || saved === 'dark' || saved === 'system' ? saved : 'system'
  } catch {
    return 'system'
  }
}

function systemTheme(): Theme {
  return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
}

/** Sincroniza la preferencia persistida, el sistema y los tokens CSS activos. */
export function ThemeProvider({ children }: PropsWithChildren) {
  const [preference, setPreference] = useState(getInitialPreference)
  const [system, setSystem] = useState<Theme>(systemTheme)
  const resolvedTheme = preference === 'system' ? system : preference

  useEffect(() => {
    const query = window.matchMedia('(prefers-color-scheme: dark)')
    const onChange = () => setSystem(query.matches ? 'dark' : 'light')
    query.addEventListener('change', onChange)
    return () => query.removeEventListener('change', onChange)
  }, [])

  useEffect(() => {
    document.documentElement.dataset.theme = resolvedTheme
    document.querySelector('meta[name="theme-color"]')?.setAttribute(
      'content',
      resolvedTheme === 'dark' ? '#0c1922' : '#f5f1e9',
    )
  }, [resolvedTheme])

  const value = useMemo(() => ({
    resolvedTheme,
    toggle: () => {
      const next = resolvedTheme === 'dark' ? 'light' : 'dark'
      // El cambio visual no debe depender de que el navegador permita persistirlo.
      try {
        window.localStorage.setItem(STORAGE_KEY, next)
      } catch {
        // Algunos entornos privados bloquean storage; el tema sigue activo en memoria.
      }
      setPreference(next)
    },
  }), [resolvedTheme])

  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>
}

/** Expone el tema activo y las acciones permitidas a los componentes. */
export function useTheme() {
  const context = useContext(ThemeContext)
  if (!context) throw new Error('useTheme debe usarse dentro de ThemeProvider')
  return context
}
