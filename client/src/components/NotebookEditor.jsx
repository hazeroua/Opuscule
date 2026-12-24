import { memo, useEffect, useLayoutEffect, useRef, useState } from 'react'
import DOMPurify from 'dompurify'
import { useApp } from '../context/useApp'
import { newPage, PAGE_HEIGHT, PAGE_WIDTH, parseNotebook } from '../utils/notebookFile'
import { defaultInkOpacity, isShapeTool, pressureOutline, shapeSamples, smoothCenterline, smoothInkPoints, useNotebookScroll } from '../utils/notebookInk'
import './NotebookEditor.css'

const pens = { pen: 'Stylo', highlighter: 'Fluo', pencil: 'Crayon', eraser: 'Gomme', line: 'Trait droit', circle: 'Cercle', rectangle: 'Rectangle' }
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
  const [opacities, setOpacities] = useState({})
  const [zoom, setZoom] = useState(1)
  const [status, setStatus] = useState('saved')
  const [photoId, setPhotoId] = useState(null)
  const [inkHistory, setInkHistory] = useState({ undo: [], redo: [] })
  const [activeZone, setActiveZone] = useState(null)
  const pending = useRef(null)
  const failed = useRef(false)
  const timer = useRef()
  const mounted = useRef(false)
  const latest = useRef(book)
  const save = useRef(saveFile)
  const editor = useRef(null)
  const desk = useRef(null)
  const zoomAnchor = useRef(null)
  const zoomRef = useRef(zoom)
  const sheetHeight = useRef(PAGE_HEIGHT)
  const selection = useRef(null)
  const input = useRef(null)
  const lastGrowth = useRef({ x: 0, y: 0 })
  save.current = saveFile
  const page = book?.pages[pageIndex]
  const photo = page?.photos.find(item => item.id === photoId)
  const continuous = book?.paper.layout === 'continuous'
  const opacity = opacities[tool] ?? defaultInkOpacity(tool)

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
    setActiveZone(null)
    setInkHistory({ undo: [], redo: [] })
    setPageIndex(index)
    if (desk.current) desk.current.scrollTo(0, 0)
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

  function replaceInk(strokes, extent) {
    setInkHistory(history => ({ undo: [...history.undo.slice(-39), page.strokes], redo: [] }))
    updatePage(target => {
      target.strokes = strokes
      if (extent?.width) target.width = extent.width
      if (extent?.height) target.height = extent.height
    })
  }

  function stepInk(direction) {
    const source = inkHistory[direction]
    if (!source.length) return
    const other = direction === 'undo' ? 'redo' : 'undo'
    updatePage(target => { target.strokes = source.at(-1) })
    setInkHistory({ [direction]: source.slice(0, -1), [other]: [...inkHistory[other], page.strokes] })
  }

  useLayoutEffect(() => {
    const anchor = zoomAnchor.current
    const paper = desk.current?.querySelector('.notebook-paper')
    if (!anchor || !paper) return
    const rect = paper.getBoundingClientRect()
    desk.current.scrollBy(rect.left + rect.width * anchor.x - anchor.clientX, rect.top + rect.height * anchor.y - anchor.clientY)
    zoomAnchor.current = null
  }, [zoom])

  function transform({ x = 0, y = 0, ratio = 1, clientX, clientY }) {
    const viewport = desk.current
    const paper = viewport?.querySelector('.notebook-paper')
    if (!paper) return
    const next = Math.max(.5, Math.min(3, zoomRef.current * ratio))
    if (Math.abs(next - zoomRef.current) > .001) {
      const rect = paper.getBoundingClientRect()
      const center = viewport.getBoundingClientRect()
      const focusX = clientX ?? center.left + center.width / 2
      const focusY = clientY ?? center.top + center.height / 2
      zoomAnchor.current = { x: (focusX - rect.left) / rect.width, y: (focusY - rect.top) / rect.height, clientX: focusX - x, clientY: focusY - y }
      zoomRef.current = next
      setZoom(next)
    } else {
      if (continuous && !readOnly && x > 4 && viewport.scrollWidth <= viewport.clientWidth + 1 && performance.now() - lastGrowth.current.x > 450) widenSheet()
      viewport.scrollBy(x, y)
    }
  }
  const viewportGestures = useNotebookScroll(mode !== 'ink', transform)

  if (!page) return <p className="notebook-error">Ce format de carnet ne peut pas être ouvert.</p>

  function updatePhoto(update) {
    if (!photo) return
    updatePage(target => {
      const item = target.photos.find(item => item.id === photoId)
      if (item) update(item)
    })
  }

  function extendSheet() {
    lastGrowth.current.y = performance.now()
    updatePage(target => { target.height = Math.ceil(sheetHeight.current) + 650 })
  }
  function widenSheet() {
    lastGrowth.current.x = performance.now()
    updatePage(target => { target.width = Math.max(PAGE_WIDTH, target.width || 0) + 500 })
  }

  function placeText(x, y) {
    const id = crypto.randomUUID()
    updatePage(target => {
      (target.textBoxes ||= []).push({ id, x, y, width: 360, html: '' })
    })
    selection.current = null
    setActiveZone(id)
    setMode('text')
  }

  return <div className="notebook-shell">
    <div className="notebook-toolbar" role="toolbar" aria-label="Outils du carnet">
      {!readOnly && <>
        <button aria-pressed={mode === 'text'} onClick={() => setMode('text')}>Clavier</button>
        <button aria-pressed={mode === 'ink'} onClick={() => { editor.current?.blur(); setMode('ink') }}>Stylet</button>
        {mode === 'text' && <>
          <button onClick={() => setMode('place-text')}>+ Zone de texte</button>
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
        {mode === 'place-text' && <button onClick={() => setMode('text')}>Annuler le placement</button>}
        {mode === 'ink' && <>
          <select aria-label="Outil de dessin" value={tool} onChange={event => { setTool(event.target.value); if (event.target.value === 'highlighter') setColor('#ffd334'); else if (tool === 'highlighter') setColor('#25232d') }}>
            {Object.entries(pens).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
          </select>
          <input type="color" value={color} aria-label="Couleur du trait" onChange={event => setColor(event.target.value)} />
          <input type="range" min="1" max="24" value={width} aria-label="Épaisseur" onChange={event => setWidth(Number(event.target.value))} />
          {tool !== 'eraser' && <label className="notebook-opacity" title="Opacité du trait">
            {Math.round(opacity * 100)} %
            <input type="range" min="5" max="100" value={Math.round(opacity * 100)} aria-label="Opacité du trait"
              onChange={event => setOpacities({ ...opacities, [tool]: Number(event.target.value) / 100 })} />
          </label>}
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
            item.x = Math.min(item.x, Math.max(PAGE_WIDTH, page.width || 0) - item.width)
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
        {book.paper.kind !== 'plain' && [['X', 'horizontal'], ['Y', 'vertical']].map(([axis, label]) => {
          const field = `spacing${axis}`
          const spacing = book.paper[field] || book.paper.spacing || 28
          return <select key={axis} aria-label={`Espacement ${label}`} value={spacing} onChange={event => change(next => { next.paper[field] = Number(event.target.value) })}>
            {[...new Set([16, 22, 28, 36, 48, spacing])].sort((a, b) => a - b).map(value => <option key={value} value={value}>{axis} · {value}</option>)}
          </select>
        })}
      </>}
      <span className="notebook-divider" />
      {(!continuous || book.pages.length > 1) && <>
        <button aria-label="Page précédente" disabled={pageIndex === 0} onClick={() => switchPage(pageIndex - 1)}>‹</button>
        <span className="notebook-page-count">{pageIndex + 1} / {book.pages.length}</span>
        <button aria-label="Page suivante" disabled={pageIndex + 1 >= book.pages.length} onClick={() => switchPage(pageIndex + 1)}>›</button>
      </>}
      {!readOnly && (continuous
        ? <>
          <button onClick={extendSheet}>+ Hauteur</button>
          <button onClick={widenSheet}>+ Largeur</button>
        </>
        : <button onClick={() => { change(next => next.pages.push(newPage())); switchPage(book.pages.length) }}>+ Page</button>)}
      {!readOnly && status === 'error' && <button onClick={flush}>Réessayer l’enregistrement</button>}
      <select aria-label="Zoom de la feuille" value={zoom} onChange={event => transform({ ratio: Number(event.target.value) / zoom })}>
        {[...new Set([.5, .75, 1, 1.25, 1.5, 2, 3, zoom])].sort((a, b) => a - b).map(amount => <option key={amount} value={amount}>{Math.round(amount * 100)} %</option>)}
      </select>
    </div>
    <div ref={desk} className="notebook-desk"
      onPointerDownCapture={event => {
        if (mode !== 'ink' && mode !== 'place-text') {
          viewportGestures.down(event, () => {}, false, !event.target.closest('button,input,[contenteditable=true],.notebook-photos.placing'))
        }
      }}
      onPointerMoveCapture={event => { if (mode !== 'ink') viewportGestures.move(event) }}
      onPointerUpCapture={event => { if (mode !== 'ink') viewportGestures.up(event) }}
      onPointerCancelCapture={event => { if (mode !== 'ink') viewportGestures.up(event) }}
      onScroll={event => {
        if (!continuous || readOnly || zoomAnchor.current) return
        const { scrollHeight, scrollTop, clientHeight, scrollWidth, scrollLeft, clientWidth } = event.currentTarget
        const now = performance.now()
        if (scrollTop > 0 && scrollHeight - scrollTop - clientHeight < 70 && now - lastGrowth.current.y > 450) extendSheet()
        if (scrollLeft > 0 && scrollWidth - scrollLeft - clientWidth < 70 && now - lastGrowth.current.x > 450) widenSheet()
      }}>
      <NotebookPage key={page.id} page={page} paper={book.paper} mode={readOnly ? 'read' : mode} editor={editor} sheetHeight={sheetHeight}
        onText={html => updatePage(target => { target.html = cleanHtml(html) })}
        placeText={placeText} activeZone={activeZone}
        selectZone={id => { setActiveZone(id); selection.current = null }}
        updateZone={(id, patch) => updatePage(target => {
          const zone = target.textBoxes?.find(item => item.id === id)
          if (zone) Object.assign(zone, patch)
        })}
        removeZone={id => updatePage(target => { target.textBoxes = target.textBoxes.filter(item => item.id !== id) })}
        photoId={photoId} selectPhoto={setPhotoId}
        movePhoto={(id, x, y) => updatePage(target => Object.assign(target.photos.find(item => item.id === id), { x, y }))}
        tool={tool} color={color} width={width} opacity={opacity} zoom={zoom} transform={transform} replaceInk={replaceInk} />
    </div>
  </div>
}

function NotebookPage({ page, paper, mode, editor, sheetHeight, onText, placeText, activeZone, selectZone, updateZone, removeZone, photoId, selectPhoto, movePhoto, tool, color, width, opacity, zoom, transform, replaceInk }) {
  const paperRef = useRef(null)
  const mainText = useRef(null)
  const drag = useRef(null)
  const [live, setLive] = useState(null)
  const [previewPhoto, setPreviewPhoto] = useState(null)
  const [height, setHeight] = useState(PAGE_HEIGHT)
  const [baseScale, setBaseScale] = useState(1)
  const scale = baseScale * zoom
  const gestures = useNotebookScroll(mode === 'ink', transform)
  const pageWidth = Math.max(PAGE_WIDTH, page.width || 0)

  useLayoutEffect(() => {
    const text = mainText.current
    text.innerHTML = cleanHtml(page.html)
    editor.current = text
    const viewport = paperRef.current.parentElement
    const measure = () => {
      const { paddingLeft, paddingRight } = getComputedStyle(viewport)
      const factor = Math.max(.1, Math.min(900, viewport.clientWidth - parseFloat(paddingLeft) - parseFloat(paddingRight)) / PAGE_WIDTH)
      setBaseScale(factor)
    }
    const observer = new ResizeObserver(measure)
    observer.observe(viewport)
    observer.observe(text)
    measure()
    return () => observer.disconnect()
  }, [])
  useLayoutEffect(() => {
    const text = mainText.current
    const measure = () => setHeight(Math.max(PAGE_HEIGHT, text.offsetHeight / scale + 112))
    const observer = new ResizeObserver(measure)
    observer.observe(text)
    measure()
    return () => observer.disconnect()
  }, [scale])

  const pageHeight = Math.max(height, page.height || 0, ...page.photos.map(item => {
    const h = item.width / (item.ratio || 1)
    return item.y + (item.rotation % 180 ? (h + item.width) / 2 : h) + 60
  }), ...(page.textBoxes || []).map(zone => zone.y + 180))
  useLayoutEffect(() => { sheetHeight.current = pageHeight }, [pageHeight, sheetHeight])
  function position(event) {
    const rect = paperRef.current.getBoundingClientRect()
    const factor = pageWidth / rect.width
    return {
      x: Math.round(Math.max(0, Math.min(pageWidth, (event.clientX - rect.left) * factor)) * 10) / 10,
      y: Math.round(Math.max(0, Math.min(pageHeight, (event.clientY - rect.top) * factor)) * 10) / 10,
      p: event.pointerType === 'pen' && event.pressure ? Math.round(event.pressure * 100) / 100 : .5,
    }
  }

  function startInk(event) {
    if (mode === 'place-text') {
      if (event.isPrimary) {
        const { x, y } = position(event)
        placeText(Math.min(x, pageWidth - 360), y)
      }
      return
    }
    if (event.pointerType === 'touch' && drag.current?.pointerType === 'pen') return
    if (gestures.down(event, () => finishInk(false))) return
    if (!event.isPrimary || (event.button > 0 && !(event.pointerType === 'pen' && event.button === 5))) return
    event.preventDefault()
    event.currentTarget.setPointerCapture(event.pointerId)
    const point = position(event)
    const effectiveTool = event.button === 5 || event.buttons === 32 ? 'eraser' : tool
    const stroke = { id: crypto.randomUUID(), tool: effectiveTool, color, opacity: effectiveTool === 'eraser' ? .24 : opacity, width: width * (effectiveTool === 'highlighter' ? 5 : 1), points: [point] }
    drag.current = { stroke, pointerId: event.pointerId, pointerType: event.pointerType }
    setLive(stroke)
  }

  function moveInk(event) {
    if (gestures.move(event)) return
    if (!drag.current?.stroke || event.pointerId !== drag.current.pointerId) return
    const { stroke } = drag.current
    const events = event.nativeEvent.getCoalescedEvents?.() || []
    for (const sample of events.length ? events : [event]) {
      const p = position(sample)
      const previous = stroke.points.at(-1)
      if (Math.hypot(previous.x - p.x, previous.y - p.y) >= .9) {
        if (isShapeTool(stroke.tool) && stroke.points.length === 2) stroke.points[1] = p
        else stroke.points.push(p)
      }
    }
    setLive({ ...stroke })
  }

  function finishInk(commit) {
    const stroke = drag.current?.stroke
    drag.current = null
    setLive(null)
    if (!commit || !stroke) return
    if (stroke.tool !== 'eraser') {
      if (isShapeTool(stroke.tool)) stroke.points = [stroke.points[0], stroke.points.at(-1)]
      const edges = paper.layout === 'continuous' ? shapeSamples(stroke.tool, stroke.points) : []
      return replaceInk([...page.strokes, stroke], {
        width: edges.some(point => point.x > pageWidth - 100) ? Math.ceil(pageWidth + 500) : null,
        height: edges.some(point => point.y > pageHeight - 100) ? Math.ceil(pageHeight + 650) : null,
      })
    }
    const remaining = page.strokes.filter(item => !stroke.points.some(point => hitsStroke(point, item)))
    if (remaining.length !== page.strokes.length) replaceInk(remaining)
  }

  const spacingX = (paper.spacingX || paper.spacing || 28) * scale
  const spacingY = (paper.spacingY || paper.spacing || 28) * scale
  return <div className="notebook-paper" ref={paperRef} data-pattern={paper.kind} data-wide={pageWidth > PAGE_WIDTH || zoom > 1}
    style={{ '--paper-color': paper.color, '--paper-x': `${spacingX}px`, '--paper-y': `${spacingY}px`, '--page-unit': `${scale}px`, width: pageWidth * scale, minHeight: pageHeight * scale }}>
    <div ref={mainText} className="notebook-rich" contentEditable={mode === 'text'} suppressContentEditableWarning
      aria-label="Texte du carnet" role="textbox" aria-multiline="true"
      onFocus={() => { editor.current = mainText.current; if (activeZone) selectZone(null) }}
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
            active.current = { id: item.id, x: Math.max(0, Math.min(pageWidth - item.width, item.x + point.x - active.origin.x)), y: Math.max(0, item.y + point.y - active.origin.y) }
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
    {(page.textBoxes || []).map(zone => <NotebookTextZone key={zone.id} zone={zone} editable={mode === 'text'} selected={activeZone === zone.id}
      scale={scale} onFocus={element => { editor.current = element; if (activeZone !== zone.id) selectZone(zone.id) }}
      onChange={html => updateZone(zone.id, { html: cleanHtml(html) })}
      onDelete={() => { if (window.confirm('Supprimer cette zone de texte ?')) removeZone(zone.id) }}
      onMove={(x, y) => updateZone(zone.id, { x: Math.max(0, Math.min(pageWidth - zone.width, x)), y: Math.max(0, y) })} />)}
    <svg aria-hidden="true" className={`notebook-ink ${mode === 'ink' ? 'drawing' : mode === 'place-text' ? 'placing-text' : ''}`} viewBox={`0 0 ${pageWidth} ${pageHeight}`}
      onContextMenu={event => mode === 'ink' && event.preventDefault()}
      onPointerDown={startInk} onPointerMove={moveInk}
      onPointerUp={event => { if (!gestures.up(event) && drag.current?.pointerId === event.pointerId) finishInk(true) }}
      onPointerCancel={event => { gestures.up(event); if (drag.current?.pointerId === event.pointerId) finishInk(false) }}>
      {page.strokes.map(stroke => <InkPath key={stroke.id} stroke={stroke} />)}
      {live && <InkPath stroke={live} />}
    </svg>
  </div>
}

function NotebookTextZone({ zone, editable, selected, scale, onFocus, onChange, onDelete, onMove }) {
  const field = useRef(null)
  const grip = useRef(null)
  const [offset, setOffset] = useState(null)
  useLayoutEffect(() => { field.current.innerHTML = cleanHtml(zone.html) }, [])
  useEffect(() => {
    if (selected && editable) field.current?.focus({ preventScroll: true })
  }, [selected, editable])

  return <section className={`notebook-text-zone ${editable && selected ? 'selected' : ''}`}
    style={{ left: (offset?.x ?? zone.x) * scale, top: (offset?.y ?? zone.y) * scale, width: zone.width * scale }}>
    <div ref={field} contentEditable={editable} suppressContentEditableWarning role="textbox"
      aria-multiline="true" aria-label="Zone de texte" onFocus={event => onFocus(event.currentTarget)}
      onInput={event => onChange(event.currentTarget.innerHTML)}
      onPaste={event => { event.preventDefault(); document.execCommand('insertText', false, event.clipboardData.getData('text/plain')) }} />
    {editable && selected && <div className="notebook-zone-actions">
      <button aria-label="Déplacer la zone de texte" onPointerDown={event => {
        event.preventDefault()
        event.currentTarget.setPointerCapture(event.pointerId)
        grip.current = { x: event.clientX, y: event.clientY }
      }} onPointerMove={event => {
        if (grip.current) setOffset({ x: zone.x + (event.clientX - grip.current.x) / scale, y: zone.y + (event.clientY - grip.current.y) / scale })
      }} onPointerUp={() => {
        if (offset) onMove(offset.x, offset.y)
        grip.current = null
        setOffset(null)
      }} onPointerCancel={() => { grip.current = null; setOffset(null) }}>↕</button>
      <button aria-label="Supprimer la zone de texte" onMouseDown={event => event.preventDefault()} onClick={onDelete}>×</button>
    </div>}
  </section>
}

const InkPath = memo(function InkPath({ stroke }) {
  const raw = stroke.points || []
  const opacity = Math.min(1, Math.max(0, stroke.opacity ?? defaultInkOpacity(stroke.tool)))
  if (isShapeTool(stroke.tool) && raw.length) {
    const from = raw[0], to = raw.at(-1)
    const style = { stroke: stroke.color, strokeWidth: stroke.width, strokeLinecap: 'round', strokeLinejoin: 'round', opacity, fill: 'none' }
    if (stroke.tool === 'line') return <line x1={from.x} x2={to.x} y1={from.y} y2={to.y} {...style} />
    if (stroke.tool === 'circle') return <circle cx={from.x} cy={from.y} r={Math.hypot(to.x - from.x, to.y - from.y)} {...style} />
    return <rect x={Math.min(from.x, to.x)} y={Math.min(from.y, to.y)} width={Math.abs(to.x - from.x)} height={Math.abs(to.y - from.y)} {...style} />
  }
  const points = smoothInkPoints(raw)
  if (!points?.length) return null
  if (stroke.tool === 'highlighter' || stroke.tool === 'eraser') {
    const thickness = stroke.tool === 'eraser' ? 34 : stroke.width
    if (points.length === 1) return <circle cx={points[0].x} cy={points[0].y} r={thickness / 2} fill={stroke.color} opacity={opacity} />
    return <path d={smoothCenterline(points)} stroke={stroke.color} strokeWidth={thickness} strokeLinecap="round" strokeLinejoin="round" opacity={opacity} fill="none" />
  }
  const { path, radii } = pressureOutline(points, stroke.width)
  return <g opacity={opacity} fill={stroke.color}>
    {points.length > 1 && <path d={path} />}
    {[0, points.length - 1].filter((i, index, list) => list.indexOf(i) === index).map(i =>
      <circle key={i} cx={points[i].x} cy={points[i].y} r={radii[i]} />)}
  </g>
})

function hitsStroke(point, stroke) {
  const points = isShapeTool(stroke.tool) ? shapeSamples(stroke.tool, stroke.points || []) : smoothInkPoints(stroke.points || [])
  return points.some((end, index) => {
    const start = points[Math.max(0, index - 1)]
    const dx = end.x - start.x, dy = end.y - start.y
    const t = Math.max(0, Math.min(1, ((point.x - start.x) * dx + (point.y - start.y) * dy) / (dx * dx + dy * dy || 1)))
    return Math.hypot(point.x - start.x - t * dx, point.y - start.y - t * dy) <= 16 + stroke.width / 2
  })
}
