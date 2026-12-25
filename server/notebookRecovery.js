function readableNotebook(content) {
  try {
    let data = JSON.parse(String(content || '').trim().replace(/^\uFEFF/, ''))
    if (typeof data === 'string') data = JSON.parse(data.trim().replace(/^\uFEFF/, ''))
    if (data?.philoweek_type !== 'notebook') return false
    const objectArray = list => Array.isArray(list) && list.every(item => item && typeof item === 'object' && !Array.isArray(item))
    const hasStrokes = list => objectArray(list) && list.every(stroke =>
      objectArray(stroke.points) && stroke.points.every(p => Number.isFinite(p.x) && Number.isFinite(p.y)))
    if (Number(data.version) === 1) return objectArray(data.blocks) &&
      data.blocks.every(block => block.type !== 'drawing' || block.strokes == null || hasStrokes(block.strokes))
    return Number(data.version) === 2 && objectArray(data.pages) && data.pages.every(page =>
      (page.photos == null || objectArray(page.photos)) &&
      (page.textBoxes == null || objectArray(page.textBoxes)) &&
      (page.strokes == null || hasStrokes(page.strokes)))
  } catch {
    return false
  }
}

module.exports = { readableNotebook }
