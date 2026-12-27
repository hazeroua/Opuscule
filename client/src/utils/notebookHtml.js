import DOMPurify from 'dompurify'
import { newPage, PAGE_HEIGHT, defaultPaper } from './notebookFile'
import { markdownParagraphs, paragraphsToHtml } from './notebookMarkdown'

const styleNames = ['color', 'background-color', 'font-size', 'font-family', 'font-weight', 'font-style', 'text-decoration', 'text-align', 'margin-left']
export function cleanHtml(html) {
  const clean = DOMPurify.sanitize(html || '', {
    ALLOWED_TAGS: ['p', 'div', 'br', 'b', 'strong', 'i', 'em', 'u', 's', 'strike', 'span', 'font', 'h1', 'h2', 'h3', 'ul', 'ol', 'li', 'blockquote'],
    ALLOWED_ATTR: ['style', 'color', 'face', 'size', 'align', 'start'],
    RETURN_DOM_FRAGMENT: true,
  })
  for (const element of clean.querySelectorAll('[style]')) {
    for (const name of Array.from(element.style)) {
      if (!styleNames.includes(name) || /url\s*\(/i.test(element.style.getPropertyValue(name))) element.style.removeProperty(name)
    }
  }
  const holder = document.createElement('div')
  holder.append(clean)
  // Zero-width spaces only hold the caret outside a formatted word while typing.
  return holder.innerHTML.replaceAll('\u200b', '')
}

/** cleanHtml of a zone being typed: only the lines that changed since `known` are cleaned again. */
export function cleanZone(element, known) {
  const nodes = [...element.childNodes]
  if (nodes.some(node => node.nodeType !== Node.ELEMENT_NODE)) return cleanHtml(element.innerHTML)
  const lines = new Map()
  const html = nodes.map(node => {
    const source = node.outerHTML
    if (!lines.has(source)) lines.set(source, known.current?.get(source) ?? cleanHtml(source))
    return lines.get(source)
  }).join('')
  known.current = lines
  return html
}

/** Lays zones out exactly like the sheet, but outside the screen. */
export function withZoneLayout(action) {
  const host = document.createElement('div')
  host.style.cssText = 'position:fixed;left:-20000px;top:0;visibility:hidden'
  document.body.append(host)
  try {
    return action((html, width, height = 0) => {
      const zone = document.createElement('div')
      zone.className = 'notebook-zone-text'
      zone.style.width = `${width}px`
      zone.style.minHeight = `${Math.max(40, height)}px`
      zone.innerHTML = cleanHtml(html)
      host.append(zone)
      return zone
    })
  } finally { host.remove() }
}

const LEFT = 65, TOP = 60, WIDTH = 870, BOTTOM = PAGE_HEIGHT - 60

async function measureImage(item) {
  if (!/^data:image\/(jpeg|png|webp);base64,/i.test(item.src)) return null
  try {
    const image = new Image()
    image.src = item.src
    await image.decode()
    return { ...item, naturalWidth: image.naturalWidth, ratio: image.naturalWidth / image.naturalHeight }
  } catch { return null }
}

/** A whole Markdown note as a notebook: cut into pages, or on a single sheet as long as needed. */
export async function notebookFromMarkdown(title, markdown, continuous = false) {
  const items = await Promise.all(markdownParagraphs(markdown, true).map(async item => {
    if (!('src' in item)) return item
    const name = (item.alt || 'image').replace(/[&<>]/g, '')
    return await measureImage(item) || { html: `<i>[${name}]</i>`, list: null, number: 0, indent: 0, heading: 0 }
  }))
  const lines = items.filter(item => !item.src)
  const heights = withZoneLayout(layout => {
    const zone = layout(paragraphsToHtml(lines), WIDTH)
    const tops = [...zone.querySelectorAll('p,li,h1,h2,h3,blockquote')].map(element => element.offsetTop)
    return tops.map((top, i) => (tops[i + 1] ?? zone.offsetHeight) - top)
  })
  const heightOf = new Map(lines.map((line, i) => [line, heights[i]]))

  const pages = [newPage()]
  let y = TOP, run = [], runTop = TOP
  function flush() {
    while (run.length && !run.at(-1).html) run.pop()
    if (run.length) (pages.at(-1).textBoxes ||= []).push({ id: crypto.randomUUID(), x: LEFT, y: Math.round(runTop), width: WIDTH, html: paragraphsToHtml(run) })
    run = []
  }
  function breakPage() { flush(); pages.push(newPage()); y = TOP }
  for (const [position, item] of items.entries()) {
    if (item.src) {
      flush()
      const width = Math.round(Math.min(WIDTH, item.naturalWidth, (BOTTOM - TOP) * item.ratio))
      const height = width / item.ratio
      if (!continuous && y + height > BOTTOM && y > TOP) breakPage()
      pages.at(-1).photos.push({ id: crypto.randomUUID(), src: item.src, caption: '', x: LEFT, y: Math.round(y), width, ratio: item.ratio, layer: 'belowText' })
      y += height + 20
      continue
    }
    const height = heightOf.get(item)
    // A title stays with the paragraph it announces, unless that one is huge.
    const next = item.heading ? Math.min(600, heightOf.get(items[position + 1]) || 90) : 0
    if (!continuous && y + height + next > BOTTOM && y > TOP) breakPage()
    if (!item.html && !run.length) continue
    if (!run.length) runTop = y
    run.push(item)
    y += height
  }
  flush()
  if (continuous) pages[0].height = Math.max(PAGE_HEIGHT, Math.ceil(y) + 60)
  return { philoweek_type: 'notebook', version: 2, title, paper: { ...defaultPaper, ...(continuous ? { layout: 'continuous' } : {}) }, pages }
}

