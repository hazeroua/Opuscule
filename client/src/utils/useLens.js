import { useEffect } from 'react'

const BEZEL = 22
const DEPTH = 46

/**
 * Réfraction du verre : une carte de déplacement tire vers l'intérieur ce qui se
 * trouve sous les bords, comme l'épaisseur d'une lentille. Seul Chromium accepte
 * un filtre SVG dans backdrop-filter; ailleurs la surface garde son simple flou.
 */
export default function useLens(ref, enabled = true) {
  useEffect(() => {
    const element = ref.current
    if (!enabled || !element || !window.chrome || !CSS.supports('backdrop-filter', 'url(#a)')) return undefined
    if (matchMedia('(prefers-reduced-transparency: reduce)').matches) return undefined
    const id = `lens-${Math.random().toString(36).slice(2, 9)}`
    const holder = document.createElement('div')
    holder.style.cssText = 'position:fixed;width:0;height:0;overflow:hidden'
    document.body.append(holder)
    let last = ''
    const draw = () => {
      const width = element.offsetWidth
      const height = element.offsetHeight
      if (!width || !height || last === `${width}x${height}`) return
      last = `${width}x${height}`
      const radius = Math.min(parseFloat(getComputedStyle(element).borderTopLeftRadius) || 0, width / 2, height / 2)
      holder.innerHTML = `<svg width="0" height="0"><filter id="${id}" x="0" y="0" width="${width}" height="${height}" filterUnits="userSpaceOnUse" color-interpolation-filters="sRGB"><feImage href="${displacementMap(width, height, radius)}" width="${width}" height="${height}" result="map"/><feDisplacementMap in="SourceGraphic" in2="map" scale="${DEPTH}" xChannelSelector="R" yChannelSelector="G"/></filter></svg>`
      element.style.setProperty('--lens', `url(#${id})`)
      element.dataset.lens = ''
    }
    const observer = new ResizeObserver(draw)
    observer.observe(element)
    draw()
    return () => {
      observer.disconnect()
      holder.remove()
      delete element.dataset.lens
    }
  }, [enabled, ref])
}

function displacementMap(width, height, radius) {
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  const context = canvas.getContext('2d')
  const image = context.createImageData(width, height)
  for (let y = 0, at = 0; y < height; y += 1) {
    for (let x = 0; x < width; x += 1, at += 4) {
      const px = x + 0.5 - width / 2
      const py = y + 0.5 - height / 2
      const qx = Math.abs(px) - width / 2 + radius
      const qy = Math.abs(py) - height / 2 + radius
      const corner = Math.hypot(Math.max(qx, 0), Math.max(qy, 0))
      const inside = radius - corner - Math.min(Math.max(qx, qy), 0)
      let dx = 0
      let dy = 0
      if (inside < BEZEL) {
        const bend = (1 - Math.max(inside, 0) / BEZEL) ** 2
        if (corner > 0) { dx = Math.max(qx, 0) / corner; dy = Math.max(qy, 0) / corner } else if (qx > qy) dx = 1
        else dy = 1
        dx *= -Math.sign(px) * bend
        dy *= -Math.sign(py) * bend
      }
      image.data[at] = 128 + dx * 127
      image.data[at + 1] = 128 + dy * 127
      image.data[at + 2] = 128
      image.data[at + 3] = 255
    }
  }
  context.putImageData(image, 0, 0)
  return canvas.toDataURL()
}
