export function createNotebookJson(title) {
  return JSON.stringify({
    philoweek_type: 'notebook', version: 1, title,
    paper: { kind: 'plain', color: '#ffffff', spacing: 28 },
    blocks: [{ id: crypto.randomUUID(), type: 'text', html: '<p></p>' }],
  }, null, 2)
}

export function isNotebookFile(file) {
  if (!file || !/\.json$/i.test(file.name || '')) return false
  try { return JSON.parse(file.content || '').philoweek_type === 'notebook' } catch { return false }
}

export function parseNotebook(content) {
  try {
    const data = JSON.parse(content)
    if (data.philoweek_type !== 'notebook' || !Array.isArray(data.blocks)) return null
    return data
  } catch { return null }
}
