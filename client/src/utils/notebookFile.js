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

export function isNotebookFile(file) {
  if (!file || !/\.json$/i.test(file.name || '')) return false
  try { return JSON.parse(file.content || '').philoweek_type === 'notebook' } catch { return false }
}

export function parseNotebook(content) {
  try {
    const data = JSON.parse(content)
    if (data.philoweek_type !== 'notebook') return null
    if (data.version === 2 && data.pages?.length && Array.isArray(data.pages)) return data
    if (data.version !== 1 || !Array.isArray(data.blocks)) return null

    // Preserve the order and coordinates of old content. Every migrated page can
    // be annotated, typed on and receive photos just like a newly created page.
    const pages = data.blocks.flatMap((block, index) => {
      const page = newPage(block.id || `ancien-${index}`)
      if (block.type === 'text') page.html = block.html || ''
      else if (block.type === 'drawing') page.strokes = block.strokes || []
      else if (block.type === 'image') {
        page.photos = [{ id: page.id, src: block.src, caption: block.caption || '', x: 70, y: 70, width: 860 }]
      } else return []
      return [page]
    })
    return { philoweek_type: 'notebook', version: 2, title: data.title, paper: { ...defaultPaper, ...data.paper }, pages: pages.length ? pages : [newPage()] }
  } catch { return null }
}
