import { useEffect, useRef, useState } from 'react'
import DOMPurify from 'dompurify'
import { useApp } from '../context/useApp'
import { parseNotebook } from '../utils/notebookFile'
import './NotebookEditor.css'

const colors = ['#222222', '#6b3ab4', '#2563a6', '#bb3854', '#248057', '#e7b629']
const safeHtml = html => DOMPurify.sanitize(html || '', { ALLOWED_TAGS: ['p', 'div', 'br', 'b', 'strong', 'i', 'em', 'u', 's', 'span', 'font', 'h1', 'h2', 'h3', 'ul', 'ol', 'li', 'blockquote'], ALLOWED_ATTR: ['style', 'color', 'face', 'size'] })
const newId = () => crypto.randomUUID()

export default function NotebookEditor({ readOnly = false }) {
  const { currentFile, saveFile, toast } = useApp()
  const [book, setBook] = useState(() => parseNotebook(currentFile?.content))
  const [tool, setTool] = useState('pen')
  const [inkColor, setInkColor] = useState('#222222')
  const [width, setWidth] = useState(3)
  const [saving, setSaving] = useState(false)
  const [dirty, setDirty] = useState(false)
  const bookRef = useRef(book)
  const dirtyRef = useRef(dirty)
  const saveTimer = useRef()
  const textSelection = useRef(null)
  const fileId = currentFile?.id
  bookRef.current = book
  dirtyRef.current = dirty

  useEffect(() => {
    setBook(parseNotebook(currentFile?.content))
    setDirty(false)
    clearTimeout(saveTimer.current)
  }, [currentFile])
  useEffect(() => {
    const rememberSelection = () => {
      const selection = window.getSelection()
      const parent = selection?.anchorNode?.parentElement
      if (selection?.rangeCount && parent?.closest('.notebook-rich')) textSelection.current = selection.getRangeAt(0).cloneRange()
    }
    document.addEventListener('selectionchange', rememberSelection)
    return () => document.removeEventListener('selectionchange', rememberSelection)
  }, [])
  useEffect(() => () => {
    clearTimeout(saveTimer.current)
    if (dirtyRef.current && fileId && bookRef.current) saveFile(fileId, JSON.stringify(bookRef.current, null, 2)).catch(() => {})
  }, [fileId, saveFile])

  function change(mutator) {
    setBook(previous => {
      const next = structuredClone(previous)
      mutator(next)
      return next
    })
    setDirty(true)
  }
  useEffect(() => {
    if (!dirty || !book) return
    clearTimeout(saveTimer.current)
    saveTimer.current = setTimeout(async () => {
      setSaving(true)
      const snapshot = JSON.stringify(bookRef.current, null, 2)
      try { await saveFile(fileId, snapshot); if (JSON.stringify(bookRef.current, null, 2) === snapshot) setDirty(false) }
      catch { /* saveFile affiche l'erreur */ }
      finally { setSaving(false) }
    }, 1200)
    return () => clearTimeout(saveTimer.current)
  }, [book, dirty, fileId, saveFile])

  if (!book) return <p className="notebook-error">Ce carnet est illisible. Son JSON peut être restauré depuis l’historique du fichier.</p>

  function add(type, extra = {}) {
    change(data => data.blocks.push({ id: newId(), type, ...extra }))
  }
  async function addPhoto(file) {
    if (!file) return
    if (!file.type.startsWith('image/')) return toast('Choisis une image.', 'error')
    try {
      const bitmap = await createImageBitmap(file)
      const scale = Math.min(1, 1600 / Math.max(bitmap.width, bitmap.height))
      const canvas = document.createElement('canvas')
      canvas.width = Math.round(bitmap.width * scale)
      canvas.height = Math.round(bitmap.height * scale)
      canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height)
      bitmap.close()
      const src = canvas.toDataURL('image/jpeg', 0.78)
      if (src.length > 3_000_000) throw new Error('Photo trop volumineuse après compression.')
      add('image', { src, caption: '' })
    } catch (error) { toast(error.message || 'Image impossible à importer', 'error') }
  }
  function command(name, value) {
    if (textSelection.current) {
      const selection = window.getSelection()
      selection.removeAllRanges()
      selection.addRange(textSelection.current)
    }
    document.execCommand(name, false, value)
  }

  return <div className="notebook-shell">
    <header className="notebook-header"><div><h2>{book.title}</h2><small>{saving ? 'Enregistrement…' : dirty ? 'Modifié' : 'Enregistré'}</small></div></header>
    {!readOnly && <div className="notebook-toolbar" role="toolbar" aria-label="Outils du carnet">
      <button onClick={() => add('text', { html: '<p></p>' })}>+ Texte</button>
      <label className="notebook-upload">+ Photo<input type="file" accept="image/*" onChange={event => { addPhoto(event.target.files?.[0]); event.target.value = '' }} /></label>
      <button onClick={() => add('drawing', { strokes: [] })}>+ Dessin</button>
      <select aria-label="Fond de page" value={book.paper?.kind || 'plain'} onChange={event => change(data => { data.paper.kind = event.target.value })}>
        <option value="plain">Blanc / couleur</option><option value="lined">Lignes</option><option value="dots">Points</option><option value="grid">Quadrillage</option>
      </select>
      <label>Fond <input type="color" value={book.paper?.color || '#ffffff'} onChange={event => change(data => { data.paper.color = event.target.value })} /></label>
      <label>Espacement <input type="range" min="16" max="48" value={book.paper?.spacing || 28} onChange={event => change(data => { data.paper.spacing = Number(event.target.value) })} /></label>
    </div>}
    {!readOnly && <div className="notebook-toolbar" role="toolbar" aria-label="Mise en forme et dessin">
      <button title="Gras" onMouseDown={event => event.preventDefault()} onClick={() => command('bold')}><b>G</b></button>
      <button title="Italique" onMouseDown={event => event.preventDefault()} onClick={() => command('italic')}><i>I</i></button>
      <button title="Souligné" onMouseDown={event => event.preventDefault()} onClick={() => command('underline')}><u>S</u></button>
      <select aria-label="Taille du texte" defaultValue="3" onChange={event => command('fontSize', event.target.value)}>{[1,2,3,4,5,6,7].map(n => <option value={n} key={n}>{[10,13,16,18,24,32,48][n-1]} px</option>)}</select>
      <select aria-label="Police" defaultValue="Arial" onChange={event => command('fontName', event.target.value)}><option>Arial</option><option>Georgia</option><option>Times New Roman</option><option>Courier New</option></select>
      <input type="color" aria-label="Couleur du texte" defaultValue="#222222" onChange={event => command('foreColor', event.target.value)} />
      <span className="notebook-separator" />
      {['pen', 'highlighter', 'pencil', 'eraser'].map(t => <button key={t} className={tool === t ? 'active' : ''} onClick={() => setTool(t)}>{({pen:'Stylo',highlighter:'Fluo',pencil:'Crayon',eraser:'Gomme'})[t]}</button>)}
      <input type="color" aria-label="Couleur du trait" value={inkColor} onChange={event => setInkColor(event.target.value)} />
      <label>Trait <input type="range" min="1" max="24" value={width} onChange={event => setWidth(Number(event.target.value))} /></label>
    </div>}
    <main className="notebook-paper" style={{ '--paper-color': book.paper?.color || '#fff', '--paper-spacing': `${book.paper?.spacing || 28}px` }} data-pattern={book.paper?.kind || 'plain'}>
      {book.blocks.map((block, index) => <section className="notebook-block" key={block.id}>
        {!readOnly && <div className="notebook-block-actions"><span>{index + 1} · {({text:'Texte',image:'Photo',drawing:'Dessin'})[block.type]}</span><button aria-label="Monter" disabled={index === 0} onClick={() => change(data => { const [b] = data.blocks.splice(index, 1); data.blocks.splice(index - 1, 0, b) })}>↑</button><button aria-label="Descendre" disabled={index === book.blocks.length - 1} onClick={() => change(data => { const [b] = data.blocks.splice(index, 1); data.blocks.splice(index + 1, 0, b) })}>↓</button><button aria-label="Supprimer" onClick={() => { if (window.confirm('Supprimer ce bloc ?')) change(data => { data.blocks.splice(index, 1) }) }}>×</button></div>}
        {block.type === 'text' && <RichBlock key={block.id} block={block} readOnly={readOnly} onChange={html => change(data => { data.blocks[index].html = safeHtml(html) })} />}
        {block.type === 'image' && <figure><img src={block.src} alt={block.caption || 'Photo du carnet'} /><figcaption>{readOnly ? block.caption : <input placeholder="Légende" value={block.caption || ''} onChange={event => change(data => { data.blocks[index].caption = event.target.value })} />}</figcaption></figure>}
        {block.type === 'drawing' && <InkBlock block={block} tool={tool} color={inkColor} width={width} readOnly={readOnly} onChange={strokes => change(data => { data.blocks[index].strokes = strokes })} />}
      </section>)}
    </main>
  </div>
}

function RichBlock({ block, readOnly, onChange }) {
  const ref = useRef(null)
  useEffect(() => { if (ref.current) ref.current.innerHTML = safeHtml(block.html) }, [block.id])
  return <div ref={ref} className="notebook-rich" contentEditable={!readOnly} suppressContentEditableWarning role="textbox" aria-label="Texte du carnet" aria-multiline="true" onInput={event => onChange(event.currentTarget.innerHTML)} />
}

function InkBlock({ block, tool, color, width, readOnly, onChange }) {
  const canvasRef = useRef(null)
  const live = useRef(null)
  const strokes = block.strokes || []
  useEffect(() => {
    const canvas = canvasRef.current
    if (!canvas) return
    const ctx = canvas.getContext('2d')
    ctx.clearRect(0, 0, 1000, 450)
    for (const stroke of [...strokes, ...(live.current ? [live.current] : [])]) {
      if (!stroke.points?.length) continue
      ctx.globalAlpha = stroke.tool === 'highlighter' ? .35 : stroke.tool === 'pencil' ? .65 : 1
      ctx.strokeStyle = stroke.color
      ctx.lineWidth = stroke.width
      ctx.lineCap = 'round'; ctx.lineJoin = 'round'
      ctx.beginPath()
      stroke.points.forEach((point, i) => { if (i) ctx.lineTo(point.x, point.y); else ctx.moveTo(point.x, point.y) })
      if (stroke.points.length === 1) ctx.lineTo(stroke.points[0].x + .1, stroke.points[0].y + .1)
      ctx.stroke()
    }
    ctx.globalAlpha = 1
  }, [strokes, block])
  const point = event => { const rect = event.currentTarget.getBoundingClientRect(); return { x: Math.round((event.clientX - rect.left) * 1000 / rect.width), y: Math.round((event.clientY - rect.top) * 450 / rect.height), p: Number((event.pressure || .5).toFixed(2)) } }
  function drawLive() { const canvas = canvasRef.current; if (!canvas || !live.current) return; const ctx = canvas.getContext('2d'); const pts = live.current.points; const a = pts[pts.length - 2] || pts[0], b = pts[pts.length - 1]; ctx.globalAlpha = tool === 'highlighter' ? .35 : tool === 'pencil' ? .65 : 1; ctx.strokeStyle = color; ctx.lineWidth = live.current.width; ctx.lineCap = 'round'; ctx.beginPath(); ctx.moveTo(a.x, a.y); ctx.lineTo(b.x + .1, b.y + .1); ctx.stroke(); ctx.globalAlpha = 1 }
  return <div className="notebook-ink"><canvas ref={canvasRef} width="1000" height="450" style={{ touchAction: readOnly ? 'auto' : 'none' }} onPointerDown={event => { if (readOnly) return; event.currentTarget.setPointerCapture(event.pointerId); if (tool === 'eraser') { const p = point(event); onChange(strokes.filter(s => !s.points?.some(q => Math.hypot(q.x-p.x,q.y-p.y) < Math.max(24,s.width*2)))); return } live.current = { id: newId(), tool, color, width: tool === 'highlighter' ? width * 5 : width, points: [point(event)] }; drawLive() }} onPointerMove={event => { if (!live.current) return; live.current.points.push(point(event)); drawLive() }} onPointerUp={() => { if (live.current) { onChange([...strokes, live.current]); live.current = null } }} onPointerCancel={() => { live.current = null }} />{!readOnly && <button onClick={() => onChange(strokes.slice(0, -1))} disabled={!strokes.length}>Annuler le dernier trait</button>}</div>
}
