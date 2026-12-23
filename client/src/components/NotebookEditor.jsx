import { memo, useEffect, useLayoutEffect, useRef, useState } from 'react'
import DOMPurify from 'dompurify'
import { useApp } from '../context/useApp'
import { newPage, PAGE_HEIGHT, PAGE_WIDTH, parseNotebook } from '../utils/notebookFile'
import './NotebookEditor.css'

const pens = { pen: 'Stylo', highlighter: 'Fluo', pencil: 'Crayon', eraser: 'Gomme' }
const paperKinds = { plain: 'Uni', lined: 'Lignes', dots: 'Points', grid: 'Quadrillage' }
const styleNames = ['color', 'background-color', 'font-size', 'font-family', 'font-weight', 'font-style', 'text-decoration', 'text-align', 'margin-left']
function cleanHtml(html) {
  const clean = DOMPurify.sanitize(html || '', {
    ALLOWED_TAGS: ['p', 'div', 'br', 'b', 'strong', 'i', 'em', 'u', 's', 'span', 'font', 'h1', 'h2', 'h3', 'ul', 'ol', 'li', 'blockquote'],
    ALLOWED_ATTR: ['style', 'color', 'face', 'size', 'align'],
    RETURN_DOM_FRAGMENT: true,
  })
  for (const element of clean.querySelectorAll('[style]')) {
    for (const name of Array.from(element.style)) {
      if (!styleNames.includes(name) || /url\s*\(/i.test(element.style.getPropertyValue(name))) element.style.removeProperty(name)
    }
  }
  const holder = document.createElement('div')
  holder.append(clean)
  return holder.innerHTML
}

export default function NotebookEditor({ readOnly = false }) {
  const { currentFile, saveFile, toast } = useApp()
  const fileId = currentFile?.id
  // Key the entire session so a tab change flushes the departing file's draft.
  return <NotebookSession key={`${fileId}:${currentFile?.content_version}`} file={currentFile} saveFile={saveFile} toast={toast} readOnly={readOnly} />
}

function NotebookSession({ file, saveFile, toast, readOnly }) {
  const [book, setBook] = useState(() => parseNotebook(file.content))
  const [pageIndex, setPageIndex] = useState(0)
  const [mode, setMode] = useState('text')
  const [tool, setTool] = useState('pen')
  const [color, setColor] = useState('#25232d')
  const [width, setWidth] = useState(4)
  const [status, setStatus] = useState('saved')
  const [photoId, setPhotoId] = useState(null)
  const [inkHistory, setInkHistory] = useState({ undo: [], redo: [] })
  const pending = useRef(null)
  const failed = useRef(false)
  const timer = useRef()
  const mounted = useRef(false)
  const latest = useRef(book)
  const save = useRef(saveFile)
  const editor = useRef(null)
  const sheetHeight = useRef(PAGE_HEIGHT)
  const selection = useRef(null)
  const input = useRef(null)
  const lastGrowth = useRef(0)
  save.current = saveFile
  const page = book?.pages[pageIndex]
  const photo = page?.photos.find(item => item.id === photoId)
  const continuous = book?.paper.layout === 'continuous'

  async function flush() {
    clearTimeout(timer.current)
    const snapshot = pending.current
    if (!snapshot) return
    pending.current = null
    failed.current = false
    if (mounted.current) setStatus('saving')
    try {
      await save.current(file.id, JSON.stringify(snapshot))
      if (mounted.current && !pending.current) setStatus('saved')
    } catch {
      if (!pending.current && latest.current === snapshot) {
        failed.current = true
        pending.current = snapshot
      }
      if (mounted.current) setStatus('error')
    }
  }

  useEffect(() => {
    mounted.current = true
    return () => {
      mounted.current = false
      clearTimeout(timer.current)
      if (!failed.current) void flush()
    }
  }, [])

  useEffect(() => {
    const rememberSelection = () => {
      const current = window.getSelection()
      if (current?.rangeCount && editor.current?.contains(current.anchorNode)) selection.current = current.getRangeAt(0).cloneRange()
    }
    const saveShortcut = event => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 's') {
        event.preventDefault()
        void flush()
      }
    }
    document.addEventListener('selectionchange', rememberSelection)
    window.addEventListener('keydown', saveShortcut)
    return () => {
      document.removeEventListener('selectionchange', rememberSelection)
      window.removeEventListener('keydown', saveShortcut)
    }
  }, [])

  function change(update) {
    const next = structuredClone(latest.current)
    update(next)
    latest.current = next
    pending.current = next
    setBook(next)
    setStatus('dirty')
    clearTimeout(timer.current)
    timer.current = setTimeout(flush, 950)
  }

  function updatePage(update, id = page.id) {
    change(next => {
      const target = next.pages.find(item => item.id === id)
      if (target) update(target)
    })
  }

  function switchPage(index) {
    selection.current = null
    setPhotoId(null)
    setInkHistory({ undo: [], redo: [] })
    setPageIndex(index)
  }

  async function importPhoto(imageFile) {
    if (!imageFile) return
    const id = page.id
    try {
      const bitmap = await createImageBitmap(imageFile)
      const scale = Math.min(1, 1500 / Math.max(bitmap.width, bitmap.height))
      const canvas = document.createElement('canvas')
      canvas.width = Math.max(1, Math.round(bitmap.width * scale))
      canvas.height = Math.max(1, Math.round(bitmap.height * scale))
      canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height)
      bitmap.close()
      const src = canvas.toDataURL('image/jpeg', 0.76)
      if (!mounted.current) return
      const item = { id: crypto.randomUUID(), src, caption: '', x: 120, y: 180, width: 580, ratio: canvas.width / canvas.height }
      updatePage(target => target.photos.push(item), id)
      setPhotoId(item.id)
      setMode('photo')
    } catch { toast('Impossible d’importer cette photo.', 'error') }
  }

  function format(command, value) {
    editor.current?.focus({ preventScroll: true })
    if (selection.current && editor.current?.contains(selection.current.startContainer)) {
      const current = window.getSelection()
      current.removeAllRanges()
      current.addRange(selection.current)
    }
    document.execCommand(command, false, value)
  }

  function replaceInk(strokes, growTo) {
    setInkHistory(history => ({ undo: [...history.undo.slice(-39), page.strokes], redo: [] }))
    updatePage(target => {
      target.strokes = strokes
      if (growTo) target.height = growTo
    })
  }

  function stepInk(direction) {
    const source = inkHistory[direction]
    if (!source.length) return
    const other = direction === 'undo' ? 'redo' : 'undo'
    updatePage(target => { target.strokes = source.at(-1) })
    setInkHistory({ [direction]: source.slice(0, -1), [other]: [...inkHistory[other], page.strokes] })
  }

  if (!page) return <p className="notebook-error">Ce format de carnet ne peut pas être ouvert.</p>

  function updatePhoto(update) {
    if (!photo) return
    updatePage(target => {
      const item = target.photos.find(item => item.id === photoId)
      if (item) update(item)
    })
  }

  function extendSheet() {
    lastGrowth.current = performance.now()
    updatePage(target => { target.height = Math.ceil(sheetHeight.current) + 650 })
  }

  return <div className="notebook-shell">
    <div className="notebook-toolbar" role="toolbar" aria-label="Outils du carnet">
      {!readOnly && <>
        <button aria-pressed={mode === 'text'} onClick={() => setMode('text')}>Clavier</button>
        <button aria-pressed={mode === 'ink'} onClick={() => { editor.current?.blur(); setMode('ink') }}>Stylet</button>
        {mode === 'text' && <>
          <select aria-label="Police" defaultValue="" onChange={event => format('fontName', event.target.value)}>
            <option value="" disabled>Police</option><option value="sans-serif">Sans</option><option value="serif">Serif</option><option value="monospace">Mono</option>
          </select>
          <select aria-label="Taille" defaultValue="" onChange={event => format('fontSize', event.target.value)}>
            <option value="" disabled>Taille</option>{[1, 2, 3, 4, 5, 6, 7].map((n, i) => <option value={n} key={n}>{[10, 13, 16, 18, 24, 32, 48][i]}</option>)}
          </select>
          {[['bold', 'G', 'Gras'], ['italic', 'I', 'Italique'], ['underline', 'S', 'Souligné']].map(([command, text, label]) =>
            <button key={command} title={label} aria-label={label} onPointerDown={event => event.preventDefault()} onClick={() => format(command)}>{text}</button>)}
          <input type="color" title="Couleur du texte" aria-label="Couleur du texte" onChange={event => format('foreColor', event.target.value)} />
          <select aria-label="Paragraphe" value="" onChange={event => format(event.target.value)}>
            <option value="" disabled>Paragraphe</option><option value="justifyLeft">Gauche</option><option value="justifyCenter">Centré</option><option value="justifyRight">Droite</option><option value="insertUnorderedList">À puces</option><option value="insertOrderedList">Numéroté</option><option value="strikeThrough">Barré</option><option value="removeFormat">Effacer le format</option>
          </select>
        </>}
        {mode === 'ink' && <>
          <select aria-label="Outil de dessin" value={tool} onChange={event => { setTool(event.target.value); if (event.target.value === 'highlighter') setColor('#ffd334'); else if (tool === 'highlighter') setColor('#25232d') }}>
            {Object.entries(pens).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
          </select>
          <input type="color" value={color} aria-label="Couleur du trait" onChange={event => setColor(event.target.value)} />
          <input type="range" min="1" max="24" value={width} aria-label="Épaisseur" onChange={event => setWidth(Number(event.target.value))} />
          <button aria-label="Annuler le trait" disabled={!inkHistory.undo.length} onClick={() => stepInk('undo')}>↶</button>
          <button aria-label="Rétablir le trait" disabled={!inkHistory.redo.length} onClick={() => stepInk('redo')}>↷</button>
          <button onClick={() => setMode('pan')}>Défiler</button>
        </>}
        <button aria-pressed={mode === 'photo'} onClick={() => page.photos.length && mode !== 'photo' ? setMode('photo') : input.current.click()}>Photo</button>
        <input ref={input} hidden type="file" accept="image/*" onChange={event => { void importPhoto(event.target.files[0]); event.target.value = '' }} />
        {mode === 'photo' && <>
          <button onClick={() => input.current.click()}>Importer</button>
          <button disabled={!photo} onClick={() => { updatePage(target => { target.photos = target.photos.filter(item => item.id !== photoId) }); setPhotoId(null) }}>Supprimer</button>
          <input type="range" aria-label="Largeur de la photo" disabled={!photo} min="100" max="920" value={photo?.width || 580} onChange={event => updatePhoto(item => {
            item.width = Number(event.target.value)
            item.x = Math.min(item.x, PAGE_WIDTH - item.width)
          })} />
          <button disabled={!photo} aria-label="Pivoter à gauche" onClick={() => updatePhoto(item => { item.rotation = ((item.rotation || 0) + 270) % 360 })}>↶ 90°</button>
          <button disabled={!photo} aria-label="Pivoter à droite" onClick={() => updatePhoto(item => { item.rotation = ((item.rotation || 0) + 90) % 360 })}>↷ 90°</button>
        </>}
        <select aria-label="Disposition des feuilles" value={continuous ? 'continuous' : 'pages'} onChange={event => change(next => { next.paper.layout = event.target.value })}>
          <option value="pages">Pages</option><option value="continuous">Feuille continue</option>
        </select>
        <select aria-label="Fond de la page" value={book.paper.kind} onChange={event => change(next => { next.paper.kind = event.target.value })}>
          {Object.entries(paperKinds).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
        </select>
        <input type="color" aria-label="Couleur du papier" value={book.paper.color} onChange={event => change(next => { next.paper.color = event.target.value })} />
        {book.paper.kind !== 'plain' && <select aria-label="Espacement du papier" value={book.paper.spacing} onChange={event => change(next => { next.paper.spacing = Number(event.target.value) })}>
          {[16, 22, 28, 36, 48, book.paper.spacing].filter((value, index, list) => list.indexOf(value) === index).map(value => <option key={value} value={value}>{value} px</option>)}
        </select>}
      </>}
      <span className="notebook-divider" />
      {(!continuous || book.pages.length > 1) && <>
        <button aria-label="Page précédente" disabled={pageIndex === 0} onClick={() => switchPage(pageIndex - 1)}>‹</button>
        <span className="notebook-page-count">{pageIndex + 1} / {book.pages.length}</span>
        <button aria-label="Page suivante" disabled={pageIndex + 1 >= book.pages.length} onClick={() => switchPage(pageIndex + 1)}>›</button>
      </>}
      {!readOnly && (continuous
        ? <button onClick={extendSheet}>+ Espace</button>
        : <button onClick={() => { change(next => next.pages.push(newPage())); switchPage(book.pages.length) }}>+ Page</button>)}
      {!readOnly && status === 'error' && <button onClick={flush}>Réessayer l’enregistrement</button>}
    </div>
    <div className="notebook-desk" onScroll={event => {
      if (!continuous || readOnly || performance.now() - lastGrowth.current < 450) return
      const { scrollHeight, scrollTop, clientHeight } = event.currentTarget
      if (scrollTop > 0 && scrollHeight - scrollTop - clientHeight < 70) extendSheet()
    }}>
      <NotebookPage key={page.id} page={page} paper={book.paper} mode={readOnly ? 'read' : mode} editor={editor} sheetHeight={sheetHeight}
        onText={html => updatePage(target => { target.html = cleanHtml(html) })}
        photoId={photoId} selectPhoto={setPhotoId}
        movePhoto={(id, x, y) => updatePage(target => Object.assign(target.photos.find(item => item.id === id), { x, y }))}
        tool={tool} color={color} width={width} replaceInk={replaceInk} />
    </div>
  </div>
}

function NotebookPage({ page, paper, mode, editor, sheetHeight, onText, photoId, selectPhoto, movePhoto, tool, color, width, replaceInk }) {
  const paperRef = useRef(null)
  const drag = useRef(null)
  const [live, setLive] = useState(null)
  const [previewPhoto, setPreviewPhoto] = useState(null)
  const [height, setHeight] = useState(PAGE_HEIGHT)
  const [scale, setScale] = useState(1)

  useLayoutEffect(() => {
    editor.current.innerHTML = cleanHtml(page.html)
    const pageElement = paperRef.current
    const text = editor.current
    const measure = () => {
      const factor = Math.max(.1, pageElement.clientWidth / PAGE_WIDTH)
      setScale(factor)
      setHeight(Math.max(PAGE_HEIGHT, (text.offsetHeight + 112 * factor) / factor))
    }
    const observer = new ResizeObserver(measure)
    observer.observe(pageElement)
    observer.observe(text)
    measure()
    return () => observer.disconnect()
  }, [])

  const pageHeight = Math.max(height, page.height || 0, ...page.photos.map(item => {
    const h = item.width / (item.ratio || 1)
    return item.y + (item.rotation % 180 ? (h + item.width) / 2 : h) + 60
  }))
  useLayoutEffect(() => { sheetHeight.current = pageHeight }, [pageHeight, sheetHeight])
  function position(event) {
    const rect = paperRef.current.getBoundingClientRect()
    const factor = PAGE_WIDTH / rect.width
    return {
      x: Math.round(Math.max(0, Math.min(PAGE_WIDTH, (event.clientX - rect.left) * factor))),
      y: Math.round(Math.max(0, Math.min(pageHeight, (event.clientY - rect.top) * factor))),
      p: event.pointerType === 'pen' && event.pressure ? Math.round(event.pressure * 100) / 100 : .5,
    }
  }

  function startInk(event) {
    if (!event.isPrimary || (event.button > 0 && !(event.pointerType === 'pen' && event.button === 5))) return
    event.preventDefault()
    event.currentTarget.setPointerCapture(event.pointerId)
    const point = position(event)
    const effectiveTool = event.button === 5 || event.buttons === 32 ? 'eraser' : tool
    const stroke = { id: crypto.randomUUID(), tool: effectiveTool, color, width: width * (effectiveTool === 'highlighter' ? 5 : 1), points: [point] }
    drag.current = { stroke }
    setLive(stroke)
  }

  function moveInk(event) {
    if (!drag.current?.stroke) return
    const { stroke } = drag.current
    const events = event.nativeEvent.getCoalescedEvents?.() || []
    stroke.points.push(...(events.length ? events : [event]).map(position))
    setLive({ ...stroke })
  }

  function finishInk(commit) {
    const stroke = drag.current?.stroke
    drag.current = null
    setLive(null)
    if (!commit || !stroke) return
    if (stroke.tool !== 'eraser') {
      const grow = paper.layout === 'continuous' && stroke.points.some(point => point.y > pageHeight - 100)
      return replaceInk([...page.strokes, stroke], grow ? Math.ceil(pageHeight + 650) : null)
    }
    const remaining = page.strokes.filter(item => !stroke.points.some(point => hitsStroke(point, item)))
    if (remaining.length !== page.strokes.length) replaceInk(remaining)
  }

  return <div className="notebook-paper" ref={paperRef} data-pattern={paper.kind}
    style={{ '--paper-color': paper.color, '--paper-spacing': `${paper.spacing * scale}px`, '--page-unit': `${scale}px`, minHeight: pageHeight * scale }}>
    <div ref={editor} className="notebook-rich" contentEditable={mode === 'text'} suppressContentEditableWarning
      aria-label="Texte du carnet" role="textbox" aria-multiline="true"
      onInput={event => onText(event.currentTarget.innerHTML)}
      onPaste={event => { event.preventDefault(); document.execCommand('insertText', false, event.clipboardData.getData('text/plain')) }} />
    <div className={`notebook-photos ${mode === 'photo' ? 'placing' : ''}`}>
      {page.photos.map(item => {
        const pos = previewPhoto?.id === item.id ? previewPhoto : item
        return <figure key={item.id} className={mode === 'photo' && item.id === photoId ? 'selected' : ''}
          style={{ left: pos.x * scale, top: pos.y * scale, width: item.width * scale, transform: `rotate(${(Number(item.rotation) || 0) % 360}deg)` }}
          onPointerDown={event => {
            if (mode !== 'photo' || !event.isPrimary) return
            event.currentTarget.setPointerCapture(event.pointerId)
            selectPhoto(item.id)
            drag.current = { photo: item, origin: position(event), current: item }
          }}
          onPointerMove={event => {
            const active = drag.current
            if (active?.photo?.id !== item.id) return
            const point = position(event)
            active.current = { id: item.id, x: Math.max(0, Math.min(PAGE_WIDTH - item.width, item.x + point.x - active.origin.x)), y: Math.max(0, item.y + point.y - active.origin.y) }
            setPreviewPhoto(active.current)
          }}
          onPointerUp={() => {
            const active = drag.current
            if (!active?.photo) return
            drag.current = null
            setPreviewPhoto(null)
            movePhoto(item.id, active.current.x, active.current.y)
          }}
          onPointerCancel={() => { drag.current = null; setPreviewPhoto(null) }}>
          {/^(data:image\/(?:jpeg|png|webp);base64,)/i.test(item.src) && <img src={item.src} draggable="false" alt={item.caption || 'Photo du carnet'} />}
          {item.caption && <figcaption>{item.caption}</figcaption>}
        </figure>
      })}
    </div>
    <svg aria-hidden="true" className={`notebook-ink ${mode === 'ink' ? 'drawing' : ''}`} viewBox={`0 0 ${PAGE_WIDTH} ${pageHeight}`}
      onContextMenu={event => mode === 'ink' && event.preventDefault()}
      onPointerDown={startInk} onPointerMove={moveInk} onPointerUp={() => finishInk(true)} onPointerCancel={() => finishInk(false)}>
      {page.strokes.map(stroke => <InkPath key={stroke.id} stroke={stroke} />)}
      {live && <InkPath stroke={live} />}
    </svg>
  </div>
}

const InkPath = memo(function InkPath({ stroke }) {
  const points = stroke.points
  if (!points?.length) return null
  const opacity = { highlighter: .33, pencil: .62, eraser: .24 }[stroke.tool] || 1
  if (stroke.tool === 'highlighter' || stroke.tool === 'eraser') {
    const path = points.length === 1 ? [points[0], { ...points[0], x: points[0].x + .1 }] : points
    return <polyline points={path.map(point => `${point.x},${point.y}`).join(' ')} stroke={stroke.color} strokeWidth={stroke.tool === 'eraser' ? 34 : stroke.width} strokeLinecap="round" strokeLinejoin="round" opacity={opacity} fill="none" />
  }
  return <g opacity={opacity} stroke={stroke.color} fill={stroke.color} strokeLinecap="round">
    {points.length === 1 && <circle cx={points[0].x} cy={points[0].y} r={stroke.width / 2} />}
    {points.slice(1).map((point, index) => {
      const from = points[index]
      return <line key={index} x1={from.x} y1={from.y} x2={point.x} y2={point.y} strokeWidth={stroke.width * (.45 + (point.p ?? .5) * 1.1)} />
    })}
  </g>
})

function hitsStroke(point, stroke) {
  return stroke.points?.some((end, index) => {
    const start = stroke.points[Math.max(0, index - 1)]
    const dx = end.x - start.x, dy = end.y - start.y
    const t = Math.max(0, Math.min(1, ((point.x - start.x) * dx + (point.y - start.y) * dy) / (dx * dx + dy * dy || 1)))
    return Math.hypot(point.x - start.x - t * dx, point.y - start.y - t * dy) <= 16 + stroke.width / 2
  })
}
