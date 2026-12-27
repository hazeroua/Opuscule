import { looksLikeMarkdown, markdownToZoneHtml } from './notebookMarkdown'

const run = (command, value) => document.execCommand(command, false, value)
const blockNames = /^(P|DIV|LI|H[1-6]|BLOCKQUOTE)$/

function select(range) {
  const selection = window.getSelection()
  selection.removeAllRanges()
  selection.addRange(range)
}

function currentBlock(field, node) {
  let element = node
  while (element && element !== field && !blockNames.test(element.nodeName)) element = element.parentNode
  return element || field
}

const closing = {
  '*': [[/(?<!\*)\*\*([^*\s](?:[^*]*[^*\s])?)\*\*$/, 'b'], [/(?<!\*)\*([^*\s](?:[^*]*[^*\s])?)\*$/, 'i']],
  _: [[/(?<![\p{L}\p{N}_])__([^_\s](?:[^_]*[^_\s])?)__$/u, 'b'], [/(?<![\p{L}\p{N}_])_([^_\s](?:[^_]*[^_\s])?)_$/u, 'i']],
  '~': [[/~~([^~\s](?:[^~]*[^~\s])?)~~$/, 's']],
  '`': [[/(?<!`)`([^`]+)`$/, 'code']],
}

/** Markdown typed by hand takes effect as soon as it is complete. */
export function typedMarkdown(field, event) {
  const selection = window.getSelection()
  // Touch keyboards compose whole words: the text is only touched once the word is finished.
  if (!(event.inputType === 'insertText' || event.type === 'compositionend') || !event.data || !selection.isCollapsed || !field.contains(selection.anchorNode)) return
  const node = selection.anchorNode, last = event.data.at(-1)
  if (last === ' ' || last === '\u00a0') {
    const block = currentBlock(field, node)
    if (/^(LI|H\d|BLOCKQUOTE)$/.test(block.nodeName) || block.parentElement?.closest('li,blockquote')) return
    const range = document.createRange()
    range.setStart(block, 0)
    range.setEnd(selection.anchorNode, selection.anchorOffset)
    // Text typed first in an empty zone has no block of its own.
    if (block === field && [...field.children].some(child => blockNames.test(child.nodeName) && range.intersectsNode(child))) return
    const marker = range.toString().replaceAll('\u200b', '').slice(0, -1)
    const heading = /^#{1,3}$/.test(marker) && `h${marker.length}`
    const box = /^(- )?\[ ?\]$/.test(marker) ? '☐ ' : /^(- )?\[x\]$/.test(marker) ? '☑ ' : null
    if (!heading && !box && !/^([-*+>]|\d{1,3}[.)])$/.test(marker)) return
    select(range)
    if (box) return run('insertText', box)
    run('delete')
    if (heading) run('formatBlock', heading)
    else if (marker === '>') run('formatBlock', 'blockquote')
    else run(/\d/.test(marker) ? 'insertOrderedList' : 'insertUnorderedList')
    return
  }
  if (!closing[last] || node.nodeType !== Node.TEXT_NODE) return
  const before = node.data.slice(0, selection.anchorOffset)
  for (const [pattern, tag] of closing[last]) {
    const match = pattern.exec(before)
    if (!match) continue
    const range = document.createRange()
    range.setStart(node, match.index)
    range.setEnd(node, before.length)
    select(range)
    const text = match[1].replaceAll('&', '&amp;').replaceAll('<', '&lt;')
    run('insertHTML', (tag === 'code' ? `<span style="font-family:monospace">${text}</span>` : `<${tag}>${text}</${tag}>`) + '\u200b')
    return
  }
}

/** Enter on an empty quote leaves it, as it already does for lists. */
export function leaveQuote(field, event) {
  if (event.key !== 'Enter' || event.shiftKey) return
  const quote = window.getSelection().anchorNode && currentBlock(field, window.getSelection().anchorNode).closest?.('blockquote')
  const block = quote && currentBlock(field, window.getSelection().anchorNode)
  if (!quote || !field.contains(quote) || block.textContent.replaceAll('\u200b', '').trim()) return
  event.preventDefault()
  run('outdent')
  run('formatBlock', 'p')
}

export function pasteText(text) {
  if (looksLikeMarkdown(text)) run('insertHTML', markdownToZoneHtml(text))
  else run('insertText', text)
}

/** Text of a zone, one line per paragraph. */
function plainLines(field) {
  let text = ''
  function walk(parent) {
    for (const node of parent.childNodes) {
      if (node.nodeType === Node.TEXT_NODE) text += node.data
      else if (node.nodeName === 'BR') { if (node.nextSibling || parent === field) text += '\n' }
      else if (blockNames.test(node.nodeName)) {
        if (text && !text.endsWith('\n')) text += '\n'
        const start = text.length
        walk(node)
        if (text.length === start || !text.endsWith('\n')) text += '\n'
      } else walk(node)
    }
  }
  walk(field)
  return text.replaceAll('\u200b', '').replaceAll('\u00a0', ' ')
}

/** Reads the raw text of the whole zone as Markdown. */
export function convertZone(field) {
  const html = markdownToZoneHtml(plainLines(field))
  field.focus({ preventScroll: true })
  const range = document.createRange()
  range.selectNodeContents(field)
  select(range)
  run('insertHTML', html)
}
