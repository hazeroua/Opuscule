import { marked } from 'marked'

// Markdown becomes the small HTML vocabulary shared by both notebook editors.
// Kept identical to NotebookMarkdown.kt: notebookMarkdown.fixture.json tests both.
export const INDENT = 26
const TABLE_WIDTH = 66
const NBSP = '\u00a0'
// Colours of the Markdown preview on paper, by title level. Same values in NotebookMarkdown.kt.
const titleColors = ['#6041ac', '#255aa8', '#8c500b', '#5c5c5c']

const escapeHtml = text => text.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;')
const unescape = text => text.replace(/&(lt|gt|quot|#39|amp);/g, (_, name) => ({ lt: '<', gt: '>', quot: '"', '#39': "'", amp: '&' })[name])
const link = html => `<span style="color:#2860b1"><u>${html}</u></span>`
const mono = (text, color) => `<span style="font-family:monospace${color ? `;color:${color}` : ''}">${escapeHtml(text)}</span>`
const tint = (parts, color, open = '', close = '') => parts.map(part => typeof part === 'string' && part.trim() ? `<span style="color:${color}">${open}${part.trim()}${close}</span>` : part)
const codeLine = text => text ? mono(text.replaceAll('\t', '    ').replaceAll(' ', NBSP)) : ''
const wikiLinks = text => text.split(/(\[\[[^\]]+\]\])/).map((part, i) =>
  i % 2 ? link(escapeHtml(part.slice(2, -2).split('|').at(-1))) : escapeHtml(part)).join('')

export const stripFrontmatter = text => text.replace(/^\uFEFF?---\r?\n[\s\S]*?\r?\n---[ \t]*(\r?\n|$)/, '')

export function looksLikeMarkdown(text) {
  return /^(#{1,6} \S|\s*[-*+] \S|\s*\d{1,3}[.)] \S|> ?\S|```|\|.+\|\s*$|-{3,}\s*$)/m.test(text) ||
    /\*\*\S[^\n]*?\*\*|~~\S[^\n]*?~~|`[^`\n]+`|\[[^\]\n]+\]\([^)\s]+\)|\[\[[^\]\n]+\]\]/.test(text)
}

const plain = (html, extra) => ({ html, heading: 0, list: null, number: 0, quote: false, indent: 0, ...extra })

/** One entry per paragraph, or `{ src, alt }` for an image. `colors` keeps those of the preview. */
export function markdownParagraphs(markdown, colors = false) {
  const output = []

  // Inline tokens as a list of lines; an image stands on its own.
  function inline(tokens) {
    const parts = ['']
    const add = html => { if (typeof parts.at(-1) === 'string') parts[parts.length - 1] += html; else parts.push(html) }
    const wrap = (children, open, close) => inline(children).forEach((part, i) => {
      if (i) parts.push('')
      if (typeof part !== 'string') parts[parts.length - 1] = part
      else if (part) add(open + part + close)
    })
    for (const token of tokens || []) {
      if (token.type === 'strong') wrap(token.tokens, '<b>', '</b>')
      else if (token.type === 'em') wrap(token.tokens, '<i>', '</i>')
      else if (token.type === 'del') wrap(token.tokens, '<s>', '</s>')
      else if (token.type === 'codespan') add(mono(unescape(token.text), colors && titleColors[0]))
      else if (token.type === 'br') parts.push('')
      else if (token.type === 'image') parts.push({ src: token.href, alt: token.text }, '')
      else if (token.type === 'html') { if (/^<br\s*\/?>/i.test(token.raw)) parts.push('') }
      else if (token.type === 'link') {
        wrap(token.tokens, '<span style="color:#2860b1"><u>', '</u></span>')
        const label = unescape(token.text)
        if (/^https?:/.test(token.href) && label !== token.href) add(escapeHtml(` (${token.href})`))
      } else unescape(token.text ?? token.raw).split('\n').forEach((text, i) => { if (i) parts.push(''); add(wikiLinks(text)) })
    }
    return parts
  }

  function push(parts, first, next = first) {
    let started = false
    parts.forEach((part, i) => {
      if (typeof part !== 'string') output.push(part)
      else if (part.trim() || (parts.length === 1 && i === 0)) {
        output.push(plain(part.trim(), started ? next : first))
        started = true
      }
    })
  }

  function table(token, context) {
    const text = cell => cell.text.replace(/<br\s*\/?>/gi, ' ').replace(/[*_`~]/g, '').trim()
    const rows = [token.header, ...token.rows].map(row => row.map(cell => unescape(text(cell))))
    const widths = rows[0].map((_, column) => Math.max(...rows.map(row => row[column].length)))
    if (widths.reduce((sum, width) => sum + width + 3, -3) <= TABLE_WIDTH) {
      rows.forEach((row, i) => {
        const line = codeLine(row.map((cell, column) => cell.padEnd(widths[column])).join(' │ '))
        output.push(plain(i ? line : `<b>${line}</b>`, context))
        if (!i) output.push(plain(codeLine(widths.map(width => '─'.repeat(width)).join('─┼─')), context))
      })
    } else for (const row of rows.slice(1)) {
      output.push(plain(row.map((cell, i) => `<b>${escapeHtml(rows[0][i])}</b> : ${escapeHtml(cell)}`).join(' — '), { ...context, list: 'ul', quote: false }))
    }
  }

  function blocks(tokens, context, top) {
    let previous = null
    for (const token of tokens) {
      if (token.type === 'space' || token.type === 'def') continue
      if (token.type === 'html' && !token.text.replace(/<!--[\s\S]*?-->|<[^>]*>/g, '').trim()) continue
      if (top && previous && previous !== 'heading') output.push(plain(''))
      previous = token.type
      if (token.type === 'heading') {
        const parts = inline(token.tokens)
        push(colors ? tint(parts, titleColors[Math.min(4, token.depth) - 1]) : parts, { ...context, heading: Math.min(3, token.depth) })
      }
      else if (token.type === 'code') token.text.split('\n').forEach(line => output.push(plain(codeLine(line), context)))
      else if (token.type === 'hr') output.push(plain('———', { ...context, align: 1 }))
      else if (token.type === 'blockquote') blocks(token.tokens, { ...context, quote: true })
      else if (token.type === 'table') table(token, context)
      else if (token.type === 'html') push(token.text.replace(/<[^>]*>/g, '').trim().split('\n').map(line => escapeHtml(unescape(line))), context)
      else if (token.type === 'list') {
        token.items.forEach((item, i) => {
          const inner = { ...context, indent: context.indent + 1 }
          const marker = item.task ? { ...context }
            : { ...context, quote: false, ...(token.ordered ? { list: 'ol', number: (Number(token.start) || 1) + i } : { list: 'ul' }) }
          const box = item.task ? (item.checked ? '☑ ' : '☐ ') : ''
          const [first, ...rest] = item.tokens.filter(child => child.type !== 'space')
          if (first?.type === 'text' || first?.type === 'paragraph') {
            const parts = inline(first.tokens || [first])
            if (typeof parts[0] === 'string') parts[0] = box + parts[0]
            push(parts, marker, inner)
            blocks(rest, inner)
          } else {
            output.push(plain(box.trim(), marker))
            blocks(first ? [first, ...rest] : [], inner)
          }
        })
      } else {
        const parts = inline(token.tokens || [token])
        push(colors && context.quote ? tint(parts, titleColors[3], '<i>', '</i>') : parts, context)
      }
    }
  }
  blocks(marked.lexer(stripFrontmatter(markdown), { gfm: true, breaks: true }), { indent: 0 }, true)
  return output
}

/** The canonical HTML of a zone. Lists stay flat: the indent is a margin. */
export function paragraphsToHtml(paragraphs) {
  let html = '', open = null, expected = 0
  for (const line of paragraphs) {
    if (open && (open !== line.list || (open === 'ol' && line.number !== expected))) { html += `</${open}>`; open = null }
    if (line.list && !open) {
      open = line.list
      html += open === 'ol' && line.number > 1 ? `<ol start="${line.number}">` : `<${open}>`
    }
    expected = line.number + 1
    const tag = line.list ? 'li' : line.heading ? `h${line.heading}` : line.quote ? 'blockquote' : 'p'
    const css = [line.align && `text-align:${line.align === 1 ? 'center' : 'end'}`, line.indent && `margin-left:${line.indent * INDENT}px`].filter(Boolean).join(';')
    html += `<${tag}${css ? ` style="${css}"` : ''}>${line.html || '<br>'}</${tag}>`
  }
  return open ? `${html}</${open}>` : html
}

/** Images cannot live inside a zone: only their name stays. */
export const markdownToZoneHtml = markdown => paragraphsToHtml(markdownParagraphs(markdown)
  .map(item => 'src' in item ? plain(`<i>[${escapeHtml(item.alt || 'image')}]</i>`) : item))
