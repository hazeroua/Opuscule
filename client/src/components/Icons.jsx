import PATHS from './iconPaths'

/** Icônes à deux tons : un aplat léger sous le dessin, tous deux dans la couleur du texte. */
export default function Icon({ name, size = 20, className = '' }) {
  const [soft, line] = PATHS[name] || PATHS.info
  return (
    <svg className={`material-icon ${className}`} width={size} height={size} viewBox="0 0 256 256" fill="currentColor" aria-hidden="true">
      {soft && <path d={soft} opacity=".2" />}
      <path d={line} />
    </svg>
  )
}
