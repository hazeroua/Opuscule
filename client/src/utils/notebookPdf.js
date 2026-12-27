import { PAGE_HEIGHT, PAGE_WIDTH } from './notebookFile'
import { withZoneLayout } from './notebookHtml'
import { defaultInkOpacity, isShapeTool, pressureOutline, smoothCenterline, smoothInkPoints } from './notebookInk'

// A sheet is as wide as an A4 page; 2.4 pixels per unit is about 290 dpi.
const POINTS = 595.28 / PAGE_WIDTH
const PIXELS = 2.4
// Tall sheets are drawn in strips: browsers limit the size of a canvas.
const STRIP = 1300
const PATTERN = '#81809655'

const loadImage = async src => {
  const image = new Image()
  image.src = src
  await image.decode()
  return image
}

function drawPattern(ctx, paper, width, top, bottom) {
  const stepX = paper.spacingX || paper.spacing || 28, stepY = paper.spacingY || paper.spacing || 28
  const firstRow = Math.floor(top / stepY)
  ctx.beginPath()
  if (paper.kind === 'dots') {
    ctx.fillStyle = '#81809677'
    for (let y = firstRow * stepY; y <= bottom; y += stepY) for (let x = 0; x <= width; x += stepX) ctx.rect(x - .9, y - .9, 1.8, 1.8)
    return ctx.fill()
  }
  if (paper.kind !== 'lined' && paper.kind !== 'grid') return
  ctx.strokeStyle = PATTERN
  ctx.lineWidth = 1
  for (let y = firstRow * stepY; y <= bottom; y += stepY) { ctx.moveTo(0, y); ctx.lineTo(width, y) }
  if (paper.kind === 'grid') for (let x = 0; x <= width; x += stepX) { ctx.moveTo(x, top); ctx.lineTo(x, bottom) }
  ctx.stroke()
}

function drawPhoto(ctx, { item, image }) {
  const height = item.width * image.naturalHeight / image.naturalWidth
  const total = height + (item.caption ? 32 : 0)
  ctx.save()
  ctx.translate(item.x + item.width / 2, item.y + total / 2)
  ctx.rotate((Number(item.rotation) || 0) * Math.PI / 180)
  ctx.drawImage(image, -item.width / 2, -total / 2, item.width, height)
  if (item.caption) {
    ctx.fillStyle = '#24232b'
    ctx.font = '16px Arial, sans-serif'
    ctx.fillText(item.caption, 4 - item.width / 2, height - total / 2 + 21, item.width - 8)
  }
  ctx.restore()
}

function drawStroke(ctx, stroke) {
  const raw = stroke.points || []
  if (!raw.length) return
  ctx.save()
  ctx.globalAlpha = Math.min(1, Math.max(0, stroke.opacity ?? defaultInkOpacity(stroke.tool)))
  ctx.strokeStyle = ctx.fillStyle = stroke.color
  ctx.lineCap = ctx.lineJoin = 'round'
  ctx.lineWidth = stroke.tool === 'eraser' ? 34 : stroke.width
  const path = new Path2D()
  if (isShapeTool(stroke.tool)) {
    const a = raw[0], b = raw.at(-1)
    if (stroke.tool === 'line') { path.moveTo(a.x, a.y); path.lineTo(b.x, b.y) }
    else if (stroke.tool === 'circle') path.arc(a.x, a.y, Math.hypot(b.x - a.x, b.y - a.y), 0, 2 * Math.PI)
    else path.rect(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.abs(b.x - a.x), Math.abs(b.y - a.y))
    ctx.stroke(path)
  } else {
    const points = smoothInkPoints(raw)
    // Same direction as the outline: opposite ones would cancel out and leave a hole at each end.
    const dot = (point, radius) => { path.moveTo(point.x + radius, point.y); path.arc(point.x, point.y, radius, 0, 2 * Math.PI, true) }
    if (stroke.tool === 'highlighter' || stroke.tool === 'eraser') {
      if (points.length > 1) ctx.stroke(new Path2D(smoothCenterline(points)))
      else { dot(points[0], ctx.lineWidth / 2); ctx.fill(path) }
    } else {
      // One path for the whole stroke: overlapping parts of a see-through one must not darken.
      const outline = pressureOutline(points, stroke.width)
      dot(points[0], outline.radii[0])
      dot(points.at(-1), outline.radii.at(-1))
      if (points.length > 1) path.addPath(new Path2D(outline.path))
      ctx.fill(path)
    }
  }
  ctx.restore()
}

/** The browser itself renders the text, so it looks exactly like the sheet. */
function textImage(markup, css, width, top, height) {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${width * PIXELS}" height="${height * PIXELS}" viewBox="0 0 ${width} ${height}">` +
    `<foreignObject x="0" y="0" width="${width}" height="${height}"><div xmlns="http://www.w3.org/1999/xhtml" style="position:relative;width:${width}px;height:${height}px;overflow:hidden;color:#24232b">` +
    `<style>${css}</style><div style="position:absolute;left:0;top:${-top}px">${markup}</div></div></foreignObject></svg>`
  return loadImage(`data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`)
}

function zoneCss() {
  let css = ''
  for (const sheet of document.styleSheets) {
    try { for (const rule of sheet.cssRules) if (rule.selectorText?.includes('.notebook-zone-text')) css += rule.cssText } catch { /* feuille externe */ }
  }
  return css.replaceAll('&', '&amp;').replaceAll('<', '&lt;')
}

async function renderPage(page, paper, css) {
  const width = Math.max(PAGE_WIDTH, page.width || 0)
  const zones = withZoneLayout(layout => (page.textBoxes || []).map(zone => {
    const element = layout(zone.html, zone.width, zone.height)
    const height = element.offsetHeight
    element.style.cssText += `;position:absolute;left:${zone.x}px;top:${zone.y}px`
    // eslint-disable-next-line no-control-regex
    return { y: zone.y, height, markup: new XMLSerializer().serializeToString(element).replace(/[\x00-\x08\x0b\x0c\x0e-\x1f]/g, '') }
  }))
  const photos = []
  for (const item of page.photos) {
    if (!/^data:image\/(?:jpeg|png|webp);base64,/i.test(item.src)) continue
    try { photos.push({ item, image: await loadImage(item.src) }) } catch { /* photo illisible : l’écran ne la montre pas non plus */ }
  }
  const height = Math.max(PAGE_HEIGHT, page.height || 0, ...zones.map(zone => zone.y + zone.height + 60), ...photos.map(({ item, image }) => {
    const h = item.width * image.naturalHeight / image.naturalWidth
    return item.y + (item.rotation % 180 ? (h + item.width) / 2 : h) + 60
  }))
  const markup = zones.map(zone => zone.markup).join('')
  const canvas = document.createElement('canvas')
  const strips = []
  for (let top = 0; top < height; top += STRIP) {
    const size = Math.min(STRIP, height - top)
    canvas.width = Math.round(width * PIXELS)
    canvas.height = Math.max(1, Math.round(size * PIXELS))
    const ctx = canvas.getContext('2d')
    ctx.setTransform(PIXELS, 0, 0, PIXELS, 0, -top * PIXELS)
    ctx.fillStyle = paper.color
    ctx.fillRect(0, top, width, size)
    drawPattern(ctx, paper, width, top, top + size)
    photos.filter(({ item }) => item.layer === 'belowText').forEach(photo => drawPhoto(ctx, photo))
    if (zones.some(zone => zone.y < top + size && zone.y + zone.height > top)) ctx.drawImage(await textImage(markup, css, width, top, size), 0, top, width, size)
    photos.filter(({ item }) => item.layer !== 'belowText').forEach(photo => drawPhoto(ctx, photo))
    page.strokes.forEach(stroke => drawStroke(ctx, stroke))
    const blob = await new Promise((resolve, reject) => canvas.toBlob(value => value ? resolve(value) : reject(new Error('Page trop grande pour ce navigateur')), 'image/jpeg', .92))
    strips.push({ top, size, width: canvas.width, height: canvas.height, data: new Uint8Array(await blob.arrayBuffer()) })
  }
  canvas.width = canvas.height = 0
  return { width, height, strips }
}

/** Minimal PDF: one page per sheet, holding its JPEG strips. */
export function writePdf(pages, title) {
  const encoder = new TextEncoder()
  const chunks = [], offsets = []
  let length = 0
  const write = part => { const bytes = typeof part === 'string' ? encoder.encode(part) : part; chunks.push(bytes); length += bytes.length }
  const object = (id, dictionary, data) => {
    offsets[id] = length
    write(`${id} 0 obj\n${dictionary}\n`)
    if (data) { write('stream\n'); write(data); write('\nendstream\n') }
    write('endobj\n')
  }
  write('%PDF-1.4\n')
  let next = 4
  const kids = []
  for (const { width, height, strips } of pages) {
    // Readers refuse pages above 14400 points.
    const unit = Math.min(POINTS, 14400 / height, 14400 / width)
    const n = value => (value * unit).toFixed(2)
    const id = next++, content = next++
    kids.push(`${id} 0 R`)
    const names = strips.map(() => next++)
    object(id, `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(width)} ${n(height)}] /Contents ${content} 0 R /Resources << /XObject << ${names.map((name, i) => `/I${i} ${name} 0 R`).join(' ')} >> >> >>`)
    const drawing = encoder.encode(strips.map((strip, i) => `q ${n(width)} 0 0 ${n(strip.size)} 0 ${n(height - strip.top - strip.size)} cm /I${i} Do Q`).join('\n'))
    object(content, `<< /Length ${drawing.length} >>`, drawing)
    strips.forEach((strip, i) => object(names[i], `<< /Type /XObject /Subtype /Image /Width ${strip.width} /Height ${strip.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${strip.data.length} >>`, strip.data))
  }
  object(1, '<< /Type /Catalog /Pages 2 0 R >>')
  object(2, `<< /Type /Pages /Count ${kids.length} /Kids [${kids.join(' ')}] >>`)
  const utf16 = '\ufeff' + title
  object(3, `<< /Title <${Array.from({ length: utf16.length }, (_, i) => utf16.charCodeAt(i).toString(16).padStart(4, '0')).join('')}> /Producer (Opuscule) >>`)
  const table = length
  write(`xref\n0 ${next}\n0000000000 65535 f \n`)
  for (let id = 1; id < next; id += 1) write(`${String(offsets[id]).padStart(10, '0')} 00000 n \n`)
  write(`trailer\n<< /Size ${next} /Root 1 0 R /Info 3 0 R >>\nstartxref\n${table}\n%%EOF\n`)
  return new Blob(chunks, { type: 'application/pdf' })
}

export async function notebookPdf(book, title) {
  const css = zoneCss()
  const pages = []
  for (const page of book.pages) pages.push(await renderPage(page, book.paper, css))
  return writePdf(pages, title)
}

function download(blob, name) {
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = name
  document.body.append(anchor)
  anchor.click()
  anchor.remove()
  setTimeout(() => URL.revokeObjectURL(url), 60000)
}

/** Exporting a notebook always gives both files: one to read, one to import back. */
export async function exportNotebook(book, title) {
  const name = title.replace(/[\\/:*?"<>|]/g, '-')
  const pdf = await notebookPdf(book, title)
  download(new Blob([JSON.stringify(book)], { type: 'application/json' }), `${name}.json`)
  // Two clicks in the same instant would keep only the last download.
  await new Promise(resolve => setTimeout(resolve, 400))
  download(pdf, `${name}.pdf`)
}
