export const PAGE_WIDTH = 1000
export const PAGE_HEIGHT = 1300
export const defaultPaper = { kind: 'plain', color: '#ffffff', spacing: 28 }

export function newPage(id = crypto.randomUUID()) {
  return { id, html: '', photos: [], strokes: [] }
}

export function createNotebookJson(title) {
  return JSON.stringify({
    philoweek_type: 'notebook', version: 2, title,
    paper: { ...defaultPaper }, pages: [newPage()],
  })
}

export function decodeNotebookJson(content) {
  try {
    let value = JSON.parse(String(content || '').replace(/^\uFEFF/, '').trim())
    if (typeof value === 'string') value = JSON.parse(value.replace(/^\uFEFF/, '').trim())
    return value && typeof value === 'object' && !Array.isArray(value) ? value : null
  } catch { return null }
}

export function isNotebookFile(file) {
  if (!file || !/\.json$/i.test(file.name || '')) return false
  const parsed = decodeNotebookJson(file.content)
  return parsed?.philoweek_type === 'notebook' || (!parsed && /"philoweek_type"\s*:\s*"notebook"/.test(file.content || ''))
}

// Pages used to carry one implicit text area. Its content becomes an ordinary
// zone and an empty one disappears. Kept identical to Notebook.kt on Android.
function movePageTextToZone(page) {
  const html = typeof page.html === 'string' ? page.html : ''
  if (!html.replace(/<[^>]*>|&nbsp;|&#160;|\s/g, '')) return { ...page, html: '' }
  const body = { id: `${page.id}-body`, x: 65, y: 60, width: 870, html }
  return { ...page, html: '', textBoxes: [body, ...(page.textBoxes || [])] }
}

export function parseNotebook(content) {
  try {
    const data = decodeNotebookJson(content)
    if (data?.philoweek_type !== 'notebook') return null
    if (Number(data.version) === 2 && Array.isArray(data.pages)) {
      const ids = new Set()
      function normalizeItems(items, prefix) {
        if (items == null) return []
        if (!Array.isArray(items) || items.some(item => !item || typeof item !== 'object' || Array.isArray(item))) throw new Error('Invalid collection')
        return items.map((item, index) => {
          let id = typeof item.id === 'string' && item.id ? item.id : `${prefix}-${index}`
          while (ids.has(id)) id += '_'
          ids.add(id)
          return { ...item, id }
        })
      }
      const pages = normalizeItems(data.pages, 'page').map(movePageTextToZone).map(page => ({
        ...page,
        photos: normalizeItems(page.photos, `${page.id}-photo`),
        strokes: normalizeItems(page.strokes, `${page.id}-stroke`).map(stroke => {
          if (!Array.isArray(stroke.points) || stroke.points.some(p => !p || !Number.isFinite(p.x) || !Number.isFinite(p.y))) throw new Error('Invalid stroke')
          return stroke
        }),
        textBoxes: normalizeItems(page.textBoxes, `${page.id}-text`),
      }))
      return { ...data, version: 2, paper: { ...defaultPaper, ...data.paper }, pages: pages.length ? pages : [newPage('page-0')] }
    }
    if (Number(data.version) !== 1 || !Array.isArray(data.blocks)) return null

    // Preserve the order and coordinates of old content. Every migrated page can
    // be annotated, typed on and receive photos just like a newly created page.
    const pages = data.blocks.flatMap((block, index) => {
      const page = newPage(block.id || `ancien-${index}`)
      if (block.type === 'text') page.html = block.html || ''
      else if (block.type === 'drawing') page.strokes = block.strokes || []
      else if (block.type === 'image') {
        page.photos = [{ id: page.id, src: block.src, caption: block.caption || '', x: 70, y: 70, width: 860 }]
      } else return []
      return [movePageTextToZone(page)]
    })
    return { philoweek_type: 'notebook', version: 2, title: data.title, paper: { ...defaultPaper, ...data.paper }, pages: pages.length ? pages : [newPage()] }
  } catch { return null }
}
