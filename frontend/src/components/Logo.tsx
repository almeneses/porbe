import { ChartNoAxesCombined } from 'lucide-react'

/** Identidad visual reutilizable de la aplicación. */
export function Logo() {
  return (
    <div className="brand" aria-label="Porbe">
      <span className="brand__mark"><ChartNoAxesCombined size={21} strokeWidth={1.8} /></span>
      <span className="brand__name">Porbe</span>
    </div>
  )
}
