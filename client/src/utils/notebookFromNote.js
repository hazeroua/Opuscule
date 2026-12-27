import { createFile } from '../api'
import { notebookFromMarkdown } from './notebookHtml'

/** Creates the notebook beside its note, which is never modified. */
export async function createNotebookFromNote(note, continuous) {
  if (/```philoweek-graph/.test(note.content || '')) throw new Error('Un graphe ne peut pas devenir un carnet.')
  const title = note.name.replace(/\.md$/i, '')
  const notebook = await notebookFromMarkdown(title, note.content || '', continuous)
  const parent_id = note.access?.can_edit === false ? null : note.parent_id || null
  for (let copy = 1; ; copy += 1) {
    const name = copy === 1 ? title : `${title} ${copy}`
    try {
      return await createFile({ parent_id, name: `${name}.json`, type: 'file', content: JSON.stringify({ ...notebook, title: name }) })
    } catch (error) { if (error.status !== 409 || copy === 30) throw error }
  }
}
