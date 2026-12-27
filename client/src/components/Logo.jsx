/**
 * Le O d'Opuscule, tracé comme en calligraphie : deux traits de plume, qui sont
 * aussi les deux pages d'un livre ouvert. Mêmes tracés dans index.html (favicon)
 * et dans l'APK (ic_launcher_*.xml, OpusculeLogo).
 */
export default function Logo({ size = 28, tile = false }) {
  const mark = (
    <g transform="rotate(28)">
      <path d="M0-26A26 26 0 0 0 0 26L0 22.6A11 22.6 0 0 1 0-22.6Z" fill="currentColor" />
      <path d="M0-26A26 26 0 0 1 0 26L0 22.6A11 22.6 0 0 0 0-22.6Z" fill="currentColor" opacity=".52" />
    </g>
  )
  return (
    <svg className={`logo ${tile ? 'logo-tile' : ''}`} width={size} height={size} viewBox={tile ? '-46 -46 92 92' : '-27 -27 54 54'} aria-hidden="true">
      {mark}
    </svg>
  )
}
