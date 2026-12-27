import { memo, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { useApp } from '../context/useApp'
import Icon from './Icons'
import { getNotebookRecovery, updateFile } from '../api'
import { newPage, PAGE_HEIGHT, PAGE_WIDTH, parseNotebook } from '../utils/notebookFile'
import { defaultInkOpacity, isShapeTool, pressureOutline, shapeSamples, smoothCenterline, smoothInkPoints, useNotebookScroll } from '../utils/notebookInk'
import { cleanHtml, cleanZone } from '../utils/notebookHtml'
import { convertZone, leaveQuote, pasteText, typedMarkdown } from '../utils/notebookTyping'
import { PenButtons, penActions, penKey, penSourceName, penSources, savePenActions } from '../utils/notebookPen'
import './NotebookEditor.css'
import { feel } from '../utils/feel'

const pens = { pen: 'Stylo', highlighter: 'Fluo', pencil: 'Crayon', eraser: 'Gomme', line: 'Trait droit', circle: 'Cercle', rectangle: 'Rectangle' }
const paperKinds = { plain: 'Uni', lined: 'Lignes', dots: 'Points', grid: 'Quadrillage' }
const views = new Map()
const MIN_ZONE_WIDTH = 80
const MIN_ZONE_HEIGHT = 40

function Tool({ icon, label, ...props }) {
  return <button type="button" className="notebook-tool" aria-label={label} title={label} {...props}><Icon name={icon} size={18} /></button>
}
export default function NotebookEditor({ readOnly = false }) {
  const { currentFile, saveFile, toast } = useApp()
  const fileId = currentFile?.id
  // Key the entire session so a tab change flushes the departing file's draft.
  return <NotebookSession key={`${fileId}:${currentFile?.content_version}`} file={currentFile} saveFile={saveFile} toast={toast} readOnly={readOnly} />
}

export function NotebookRecovery({ file, recognized = true, onOpenSource }) {
  const { openFile } = useApp()
  const [revision, setRevision] = useState(null)
  const [message, setMessage] = useState('')
  const [loading, setLoading] = useState(false)
  const canEdit = file.access?.can_edit !== false
  async function recover(apply = false) {
    setLoading(true)
    setMessage('')
    try {
      if (apply && revision) {
        await updateFile(file.id, { content: revision.content, base_version: revision.base_version })
        if (!await openFile(file.id)) setMessage('Version restaurée. Rechargez le carnet pour la consulter.')
      } else {
        const result = await getNotebookRecovery(file.id)
        setRevision(result.revision)
        if (!result.revision) setMessage('Aucune version de carnet lisible n’a été trouvée dans l’historique.')
      }
    } catch (error) {
      setRevision(null)
      setMessage(error.message)
    } finally { setLoading(false) }
  }
  return <section className="notebook-recovery">
    <Icon name="alert" size={24} />
    <h2>{file.name.replace(/\.json$/i, '')}</h2>
    <p>{recognized ? 'Le contenu de ce carnet est illisible.' : 'Le contenu de ce fichier JSON est illisible.'}</p>
    <div className="notebook-recovery-actions">
      <button className="btn-secondary" disabled={loading} onClick={() => openFile(file.id)}>Recharger</button>
      {canEdit && !revision && <button className="btn-primary" disabled={loading} onClick={() => recover()}>Chercher une version précédente</button>}
      {onOpenSource && <button className="btn-secondary" disabled={loading} onClick={onOpenSource}>Afficher le JSON brut</button>}
    </div>
    {revision && <div>
      <p>Version du {new Date(revision.created_at.replace(' ', 'T') + (/Z$|[+-]\d\d:\d\d$/.test(revision.created_at) ? '' : 'Z')).toLocaleString('fr-FR')}</p>
      <button className="btn-primary" disabled={loading} onClick={() => recover(true)}>Restaurer cette version</button>
    </div>}
    {message && <p role="status">{message}</p>}
  </section>
}

function NotebookSession({ file, saveFile, toast, readOnly }) {
  const [book, setBook] = useState(() => parseNotebook(file.content))
  const [pageIndex, setPageIndex] = useState(() => Math.min(views.get(file.id)?.pageIndex ?? 0, (book?.pages.length || 1) - 1))
  const [mode, setMode] = useState(() => views.get(file.id)?.mode ?? 'text')
  const [tool, setTool] = useState('pen')
  const [color, setColor] = useState('#25232d')
  const [width, setWidth] = useState(4)
  const [opacities, setOpacities] = useState({})
  const page = book?.pages[pageIndex]
  const [zoom, setZoom] = useState(() => views.get(file.id)?.pages.get(page?.id)?.zoom ?? 1)
  const [fingerInk, setFingerInk] = useState(false)
  const [status, setStatus] = useState('saved')
  const [photoId, setPhotoId] = useState(null)
  // Earlier and later versions of this page: strokes, text, zones and photos together.
  const history = useRef({ undo: [], redo: [], step: '', time: 0 })
  const [steps, setSteps] = useState({ undo: 0, redo: 0, revision: 0 })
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
  const paperSettings = useRef(null)
  const [textStyle, setTextStyle] = useState({})
  const [exporting, setExporting] = useState(false)
  const penTool = useRef('pen')
  const performPen = useRef(null)
  const historyKeys = useRef(null)
  const [penButtons] = useState(() => new PenButtons(action => performPen.current(action)))
  const lastGrowth = useRef(0)
  save.current = saveFile
  const photo = page?.photos.find(item => item.id === photoId)
  const continuous = book?.paper.layout === 'continuous'
  const opacity = opacities[tool] ?? defaultInkOpacity(tool)
  const editing = !readOnly && mode !== 'read'
  const modeRef = useRef(mode)
  modeRef.current = mode

  useLayoutEffect(() => {
    const viewport = desk.current
    if (!viewport || !page) return
    const view = views.get(file.id) || { pages: new Map() }
    views.delete(file.id)
    views.set(file.id, view)
    if (views.size > 48) views.delete(views.keys().next().value)
    view.pageIndex = pageIndex
    const restore = view.pages.get(page.id)
    viewport.scrollTo(restore?.left ?? 0, restore?.top ?? 0)
    let left = viewport.scrollLeft
    let top = viewport.scrollTop
    const rememberScroll = () => { left = viewport.scrollLeft; top = viewport.scrollTop }
    viewport.addEventListener('scroll', rememberScroll)
    return () => {
      viewport.removeEventListener('scroll', rememberScroll)
      view.pages.set(page.id, { left, top, zoom: zoomRef.current })
      view.mode = modeRef.current === 'place-text' ? 'text' : modeRef.current
    }
  }, [file.id, page?.id, pageIndex])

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
      if (current?.rangeCount && editor.current?.contains(current.anchorNode)) {
        selection.current = current.getRangeAt(0).cloneRange()
        readTextStyle()
      }
    }
    const saveShortcut = event => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 's') {
        event.preventDefault()
        void flush()
      } else historyKeys.current(event)
    }
    document.addEventListener('selectionchange', rememberSelection)
    window.addEventListener('keydown', saveShortcut)
    return () => {
      document.removeEventListener('selectionchange', rememberSelection)
      window.removeEventListener('keydown', saveShortcut)
    }
  }, [])

  function change(update) {
    // Only what an update may modify is copied: long texts, images and strokes are shared with earlier versions.
    const copies = items => items?.map(item => ({ ...item }))
    const book = latest.current
    const next = { ...book, paper: { ...book.paper }, pages: book.pages.map(item => ({ ...item, photos: copies(item.photos), textBoxes: copies(item.textBoxes) })) }
    update(next)
    latest.current = next
    pending.current = next
    setBook(next)
    setStatus('dirty')
    clearTimeout(timer.current)
    timer.current = setTimeout(flush, 950)
  }

  /** Close changes sharing a step are undone together; an empty one stands alone, null is never undone. */
  function updatePage(update, { id = page.id, step = '' } = {}) {
    if (step !== null && id === page.id) {
      const past = history.current, now = performance.now()
      if (!step || step !== past.step || now - past.time > 1500) past.undo = recentHistory([...past.undo, latest.current.pages.find(item => item.id === id)])
      Object.assign(past, { redo: [], step, time: now })
      showSteps()
    }
    change(next => {
      const target = next.pages.find(item => item.id === id)
      if (target) update(target)
    })
  }

  function showSteps(back = 0) {
    const { undo, redo } = history.current
    setSteps(old => old.undo === undo.length && old.redo === redo.length && !back ? old : { undo: undo.length, redo: redo.length, revision: old.revision + back })
  }

  function stepHistory(direction) {
    const past = history.current
    if (!editing || !past[direction].length) return
    const other = direction === 'undo' ? 'redo' : 'undo'
    const target = past[direction].at(-1)
    past[other] = [...past[other], latest.current.pages.find(item => item.id === page.id)]
    past[direction] = past[direction].slice(0, -1)
    past.step = ''
    if (activeZone && !target.textBoxes?.some(zone => zone.id === activeZone)) releaseEditor()
    if (!target.photos.some(item => item.id === photoId)) setPhotoId(null)
    // The sheet keeps its size: it may have grown for something else.
    updatePage(next => Object.assign(next, { strokes: target.strokes, photos: target.photos, textBoxes: target.textBoxes }), { step: null })
    showSteps(1)
  }
  historyKeys.current = event => {
    if (!(event.ctrlKey || event.metaKey) || event.altKey || !editing) return
    const key = event.key.toLowerCase()
    const direction = key === 'z' ? (event.shiftKey ? 'redo' : 'undo') : key === 'y' ? 'redo' : null
    // Other fields of the page keep their own undo.
    const field = event.target.closest?.('input:not([type=range],[type=color],[type=checkbox]),textarea,[contenteditable=true]')
    if (!direction || (field && !desk.current?.contains(field)) || document.querySelector('.modal-overlay')) return
    event.preventDefault()
    stepHistory(direction)
  }

  function releaseEditor() {
    editor.current?.blur()
    editor.current = null
    selection.current = null
    setActiveZone(null)
    setTextStyle({})
  }

  function switchPage(index) {
    if (index !== pageIndex) feel('page')
    releaseEditor()
    setPhotoId(null)
    history.current = { undo: [], redo: [], step: '', time: 0 }
    showSteps()
    const next = views.get(file.id)?.pages.get(latest.current.pages[index]?.id)
    setPageIndex(index)
    setZoom(next?.zoom ?? 1)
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
      const ratio = canvas.width / canvas.height
      const rect = desk.current?.querySelector('.notebook-paper')?.getBoundingClientRect()
      const viewport = desk.current?.getBoundingClientRect()
      const pageWidth = Math.max(PAGE_WIDTH, page.width || 0)
      const factor = rect ? pageWidth / rect.width : 1
      const centerX = rect && viewport ? (viewport.left + viewport.width / 2 - rect.left) * factor : 500
      const centerY = rect && viewport ? (viewport.top + viewport.height / 2 - rect.top) * factor : 420
      const item = { id: crypto.randomUUID(), src, caption: '', x: Math.max(0, Math.min(pageWidth - 580, centerX - 290)),
        y: Math.max(0, Math.min(sheetHeight.current - 100, centerY - 290 / ratio)), width: 580, ratio, layer: 'belowText' }
      updatePage(target => target.photos.push(item), { id })
      setPhotoId(item.id)
      setMode('photo')
    } catch { toast('Impossible d’importer cette photo.', 'error') }
  }

  function chooseTool(next) {
    if (next === 'highlighter') setColor('#ffd334')
    else if (tool === 'highlighter') setColor('#25232d')
    if (tool !== next) penTool.current = tool
    setTool(next)
  }

  performPen.current = action => {
    if (action === 'next' && pageIndex + 1 < book.pages.length) switchPage(pageIndex + 1)
    else if (action === 'previous' && pageIndex > 0) switchPage(pageIndex - 1)
    if (readOnly) return
    if (action === 'undo' || action === 'redo') stepHistory(action)
    else if (action === 'keyboard') { releaseEditor(); setMode(mode === 'ink' ? 'text' : 'ink') }
    // A click brings the tool back out, a second one returns to the previous tool.
    else if (action === 'eraser' || action === 'highlighter') {
      if (mode !== 'ink') { releaseEditor(); setMode('ink'); if (tool !== action) chooseTool(action) }
      else chooseTool(tool === action ? (penTool.current === action ? 'pen' : penTool.current) : action)
    }
  }

  useEffect(() => {
    const down = event => {
      const source = penKey(event)
      if (!source || !(penButtons.listening || (penButtons.actions[source] || 'none') !== 'none')) return
      event.preventDefault()
      if (!event.repeat) penButtons.press(source)
    }
    const up = event => { const source = penKey(event); if (source) penButtons.release(source) }
    window.addEventListener('keydown', down, true)
    window.addEventListener('keyup', up, true)
    return () => { window.removeEventListener('keydown', down, true); window.removeEventListener('keyup', up, true) }
  }, [penButtons])

  async function exportFiles() {
    setExporting(true)
    try {
      const { exportNotebook } = await import('../utils/notebookPdf')
      await exportNotebook(latest.current, file.name.replace(/\.json$/i, ''))
      toast('Carnet exporté : un fichier JSON et un PDF')
    } catch (error) { toast(`Export impossible : ${error.message}`, 'error') } finally { if (mounted.current) setExporting(false) }
  }

  function readTextStyle() {
    const on = command => document.queryCommandState(command)
    const face = document.queryCommandValue('fontName').replace(/["']/g, '').toLowerCase()
    const block = document.queryCommandValue('formatBlock').toLowerCase()
    setTextStyle({
      paragraph: /^h[1-3]$|^blockquote$/.test(block) ? block : on('insertUnorderedList') ? 'insertUnorderedList' : on('insertOrderedList') ? 'insertOrderedList' : 'p',
      bold: on('bold'), italic: on('italic'), underline: on('underline'),
      font: ['serif', 'monospace', 'cursive'].includes(face) ? face : 'sans-serif',
      // 21px is the unformatted size; the legacy command has no name for it.
      size: getComputedStyle(window.getSelection().anchorNode?.parentElement || document.body).fontSize === '21px' ? '' : document.queryCommandValue('fontSize'),
    })
  }

  function formatParagraph(value) {
    if (value === 'p' && /^insert/.test(textStyle.paragraph)) format(textStyle.paragraph)
    else if (value === 'p' && textStyle.paragraph === 'blockquote') { format('outdent'); format('formatBlock', 'p') }
    else if (/^(p|h\d|blockquote)$/.test(value)) format('formatBlock', value)
    else format(value)
  }

  function format(command, value) {
    if (!editor.current) return
    editor.current?.focus({ preventScroll: true })
    if (selection.current && editor.current?.contains(selection.current.startContainer)) {
      const current = window.getSelection()
      current.removeAllRanges()
      current.addRange(selection.current)
    }
    document.execCommand(command, false, value)
    readTextStyle()
  }

  function replaceInk(strokes, extent) {
    updatePage(target => {
      target.strokes = strokes
      if (extent?.height) target.height = extent.height
    })
  }

  useLayoutEffect(() => {
    const anchor = zoomAnchor.current
    const paper = desk.current?.querySelector('.notebook-paper')
    if (!anchor || !paper) return
    const rect = paper.getBoundingClientRect()
    desk.current.scrollBy(rect.left + rect.width * anchor.x - anchor.clientX, rect.top + rect.height * anchor.y - anchor.clientY)
    zoomAnchor.current = null
  }, [zoom])

  useLayoutEffect(() => { zoomRef.current = zoom }, [zoom])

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
      viewport.scrollBy(x, y)
    }
  }
  const viewportGestures = useNotebookScroll(mode !== 'ink', transform, () => modeRef.current === 'text')

  if (!page) return <NotebookRecovery file={file} />

  function updatePhoto(update, step) {
    if (!photo) return
    updatePage(target => {
      const item = target.photos.find(item => item.id === photoId)
      if (item) update(item)
    }, { step })
  }

  function extendSheet() {
    lastGrowth.current = performance.now()
    updatePage(target => { target.height = Math.ceil(sheetHeight.current) + 650 }, { step: null })
  }
  function widenSheet() {
    updatePage(target => { target.width = Math.max(PAGE_WIDTH, target.width || 0) + 500 }, { step: null })
  }

  function placeText(area) {
    const id = crypto.randomUUID()
    updatePage(target => {
      (target.textBoxes ||= []).push({ id, ...area, html: '' })
    })
    selection.current = null
    setActiveZone(id)
    setMode('text')
  }

  return <div className="notebook-shell">
    <div className="notebook-toolbar" role="group" aria-label="Outils du carnet">
      {!readOnly &&
        <div className="notebook-modes" role="group" aria-label="Mode du carnet">
          <Tool icon="edit" label="Stylet" aria-pressed={mode === 'ink'} onClick={() => { releaseEditor(); setMode('ink') }} />
          <Tool icon="keyboard" label="Clavier" aria-pressed={mode === 'text' || mode === 'place-text'} onClick={() => setMode('text')} />
          <Tool icon="image" label="Photo" aria-pressed={mode === 'photo'} onClick={() => {
            releaseEditor()
            setMode('photo')
            setPhotoId(photoId || page.photos[0]?.id || null)
          }} />
          <Tool icon="book" label="Lecture" aria-pressed={mode === 'read'} onClick={() => { releaseEditor(); setMode('read') }} />
        </div>
      }
      <div className="notebook-mode-tools" key={readOnly ? 'read-only' : mode}>
      {!readOnly && <>
        {['ink', 'text', 'photo'].includes(mode) && <>
          <Tool icon="undo" label="Annuler (Ctrl+Z)" disabled={!steps.undo} onPointerDown={event => event.preventDefault()} onClick={() => stepHistory('undo')} />
          <Tool icon="redo" label="Rétablir (Ctrl+Y)" disabled={!steps.redo} onPointerDown={event => event.preventDefault()} onClick={() => stepHistory('redo')} />
          <span className="notebook-divider" />
        </>}
        {mode === 'text' && <>
          <button onClick={() => { releaseEditor(); setMode('place-text') }}>+ Zone de texte</button>
          <select aria-label="Police" disabled={!activeZone} value={textStyle.font || ''} onChange={event => format('fontName', event.target.value)}>
            <option value="" disabled>Police</option><option value="sans-serif">Sans</option><option value="serif">Serif</option><option value="monospace">Mono</option><option value="cursive">Manuscrite</option>
          </select>
          <select aria-label="Taille" disabled={!activeZone} value={textStyle.size || ''} onChange={event => format('fontSize', event.target.value)}>
            <option value="" disabled>Taille</option>{[1, 2, 3, 4, 5, 6, 7].map((n, i) => <option value={n} key={n}>{[10, 13, 16, 18, 24, 32, 48][i]}</option>)}
          </select>
          {[['bold', 'G', 'Gras'], ['italic', 'I', 'Italique'], ['underline', 'S', 'Souligné']].map(([command, text, label]) =>
            <button key={command} title={label} aria-label={label} disabled={!activeZone} aria-pressed={!!textStyle[command]} onPointerDown={event => event.preventDefault()} onClick={() => format(command)}>{text}</button>)}
          <input type="color" disabled={!activeZone} title="Couleur du texte" aria-label="Couleur du texte" onChange={event => format('foreColor', event.target.value)} />
          <select aria-label="Paragraphe" disabled={!activeZone} value={textStyle.paragraph || ''} onChange={event => formatParagraph(event.target.value)}>
            <option value="" disabled>Paragraphe</option><option value="p">Texte</option><option value="h1">Titre 1</option><option value="h2">Titre 2</option><option value="h3">Titre 3</option><option value="insertUnorderedList">À puces</option><option value="insertOrderedList">Numéroté</option><option value="blockquote">Citation</option>
          </select>
          <select aria-label="Alignement et format" disabled={!activeZone} value="" onChange={event => format(event.target.value)}>
            <option value="" disabled>Format</option><option value="justifyLeft">Gauche</option><option value="justifyCenter">Centré</option><option value="justifyRight">Droite</option><option value="strikeThrough">Barré</option><option value="removeFormat">Effacer le format</option>
          </select>
          <button disabled={!activeZone} title="Mettre en forme le Markdown écrit dans cette zone" onPointerDown={event => event.preventDefault()} onClick={() => { if (editor.current) convertZone(editor.current) }}>Markdown</button>
        </>}
        {mode === 'place-text' && <><span className="notebook-page-count">Dessine la zone sur la feuille, ou clique à un endroit</span><button onClick={() => setMode('text')}>Annuler</button></>}
        {mode === 'ink' && <>
          <select aria-label="Outil de dessin" value={tool} onChange={event => chooseTool(event.target.value)}>
            {Object.entries(pens).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
          </select>
          <input type="color" value={color} aria-label="Couleur du trait" onChange={event => setColor(event.target.value)} />
          <input type="range" min="1" max="24" value={width} aria-label="Épaisseur" onChange={event => setWidth(Number(event.target.value))} />
          {tool !== 'eraser' && <label className="notebook-opacity" title="Opacité du trait">
            {Math.round(opacity * 100)} %
            <input type="range" min="5" max="100" value={Math.round(opacity * 100)} aria-label="Opacité du trait"
              onChange={event => setOpacities({ ...opacities, [tool]: Number(event.target.value) / 100 })} />
          </label>}
          <Tool icon="hand" label="Dessiner au doigt" aria-pressed={fingerInk} onClick={() => setFingerInk(!fingerInk)} />
        </>}
        <input ref={input} hidden type="file" accept="image/*" onChange={event => { void importPhoto(event.target.files[0]); event.target.value = '' }} />
        {mode === 'photo' && <>
          <Tool icon="upload" label="Importer une photo" onClick={() => input.current.click()} />
          <Tool icon="trash" label="Supprimer la photo" disabled={!photo} onClick={() => { updatePage(target => { target.photos = target.photos.filter(item => item.id !== photoId) }); setPhotoId(null) }} />
          <input type="range" aria-label="Largeur de la photo" title="Largeur de la photo" disabled={!photo} min="100" max={Math.max(PAGE_WIDTH, page.width || 0)} value={photo?.width || 580} onChange={event => updatePhoto(item => {
            item.width = Number(event.target.value)
            item.x = Math.min(item.x, Math.max(PAGE_WIDTH, page.width || 0) - item.width)
          }, `${photoId} largeur`)} />
          <Tool icon="rotateLeft" label="Pivoter la photo à gauche" disabled={!photo} onClick={() => updatePhoto(item => { item.rotation = ((item.rotation || 0) + 270) % 360 })} />
          <Tool icon="rotateRight" label="Pivoter la photo à droite" disabled={!photo} onClick={() => updatePhoto(item => { item.rotation = ((item.rotation || 0) + 90) % 360 })} />
          <select aria-label="Plan de la photo" disabled={!photo} value={photo?.layer === 'belowText' ? 'belowText' : 'aboveText'}
            onChange={event => updatePhoto(item => { item.layer = event.target.value })}>
            <option value="belowText">Sous le texte</option><option value="aboveText">Sur le texte</option>
          </select>
        </>}
        {(mode === 'ink' || mode === 'text') && <PenSettings pen={penButtons} />}
        {editing && <>
          <Tool icon="file" label="Réglages du papier" aria-haspopup="dialog" onClick={event => {
            const rect = event.currentTarget.getBoundingClientRect()
            const panel = paperSettings.current
            panel.style.top = `${rect.bottom + 5}px`
            panel.style.left = `${Math.max(8, Math.min(rect.left, window.innerWidth - 248))}px`
            panel.togglePopover()
          }} />
          <div className="notebook-settings-panel" ref={paperSettings} popover="auto" role="dialog" aria-label="Réglages du papier">
            <label>Disposition
              <select aria-label="Disposition des feuilles" value={continuous ? 'continuous' : 'pages'} onChange={event => change(next => { next.paper.layout = event.target.value })}>
                <option value="pages">Pages</option><option value="continuous">Feuille continue</option>
              </select>
            </label>
            <label>Motif
              <select aria-label="Fond de la page" value={book.paper.kind} onChange={event => change(next => { next.paper.kind = event.target.value })}>
                {Object.entries(paperKinds).map(([value, name]) => <option key={value} value={value}>{name}</option>)}
              </select>
            </label>
            <label>Couleur
              <input type="color" aria-label="Couleur du papier" value={book.paper.color} onChange={event => change(next => { next.paper.color = event.target.value })} />
            </label>
            {book.paper.kind !== 'plain' && [['X', 'horizontal'], ['Y', 'vertical']].map(([axis, label]) => {
              const field = `spacing${axis}`
              const spacing = book.paper[field] || book.paper.spacing || 28
              return <label key={axis}>{`Espacement ${label}`}
                <select aria-label={`Espacement ${label}`} value={spacing} onChange={event => change(next => { next.paper[field] = Number(event.target.value) })}>
                  {[...new Set([16, 22, 28, 36, 48, spacing])].sort((a, b) => a - b).map(value => <option key={value} value={value}>{value}</option>)}
                </select>
              </label>
            })}
          </div>
        </>}
      </>}
      {editing && (continuous
        ? <>
          <button onClick={extendSheet}>+ Hauteur</button>
          <button onClick={widenSheet}>+ Largeur</button>
        </>
        : <Tool icon="plus" label="Ajouter une page" onClick={() => { change(next => next.pages.push(newPage())); switchPage(book.pages.length) }} />)}
      {!readOnly && status === 'error' && <button onClick={flush}>Réessayer l’enregistrement</button>}
      </div>
      <Tool icon="download" label={exporting ? 'Export en cours' : 'Exporter en JSON et en PDF'} disabled={exporting} onClick={exportFiles} />
      <span className="notebook-divider" />
      {(!continuous || book.pages.length > 1) && <>
        <button aria-label="Page précédente" disabled={pageIndex === 0} onClick={() => switchPage(pageIndex - 1)}><Icon name="caretLeft" size={16} /></button>
        <span className="notebook-page-count">{pageIndex + 1} / {book.pages.length}</span>
        <button aria-label="Page suivante" disabled={pageIndex + 1 >= book.pages.length} onClick={() => switchPage(pageIndex + 1)}><Icon name="caretRight" size={16} /></button>
      </>}
      <select aria-label="Zoom de la feuille" value={zoom} onChange={event => transform({ ratio: Number(event.target.value) / zoom })}>
        {[...new Set([.5, .75, 1, 1.25, 1.5, 2, 3, zoom])].sort((a, b) => a - b).map(amount => <option key={amount} value={amount}>{Math.round(amount * 100)} %</option>)}
      </select>
    </div>
    <div ref={desk} className={`notebook-desk ${editing ? '' : 'reading'}`}
      onPointerDownCapture={event => {
        penButtons.sync(event)
        if (mode === 'text' && event.pointerType === 'pen') {
          // The pen moves the sheet from anywhere, text included; a simple tap still places the caret.
          if (event.target.closest('button,input')) return
          if (event.target.closest('[contenteditable=true]')) event.preventDefault()
          viewportGestures.down(event, () => {}, false, true)
          return
        }
        if (mode !== 'ink') {
          if (viewportGestures.down(event, () => {}, false, !(!editing || mode === 'place-text' || event.target.closest('button,input,[contenteditable=true],.notebook-photos.placing')))) event.stopPropagation()
        }
      }}
      onPointerMoveCapture={event => {
        penButtons.sync(event)
        if (mode !== 'ink' && viewportGestures.move(event)) event.stopPropagation()
      }}
      onPointerUpCapture={event => {
        penButtons.sync(event)
        if (mode === 'ink') return
        const target = document.elementFromPoint(event.clientX, event.clientY)?.closest?.('[contenteditable=true]')
        if (viewportGestures.up(event)) event.stopPropagation()
        else if (mode === 'text' && event.pointerType === 'pen' && target && event.currentTarget.contains(target)) placeCaret(target, event)
      }}
      onPointerCancelCapture={event => { penButtons.sync(event); if (mode !== 'ink') viewportGestures.up(event) }}
      onScroll={event => {
        if (!continuous || !editing || zoomAnchor.current) return
        // Downwards only: the width is chosen with its button.
        const { scrollHeight, scrollTop, clientHeight } = event.currentTarget
        if (scrollTop > 0 && scrollHeight - scrollTop - clientHeight < 70 && performance.now() - lastGrowth.current > 450) extendSheet()
      }}>
      <NotebookPage key={page.id} page={page} paper={book.paper} mode={readOnly ? 'read' : mode} editor={editor} sheetHeight={sheetHeight}
        placeText={placeText} activeZone={activeZone} revision={steps.revision} stepHistory={stepHistory}
        selectZone={id => { if (id) { setActiveZone(id); selection.current = null } else releaseEditor() }}
        updateZone={(id, patch, step) => updatePage(target => {
          const zone = target.textBoxes?.find(item => item.id === id)
          if (zone) Object.assign(zone, patch)
        }, { step: step && `${id} ${step}` })}
        removeZone={id => { releaseEditor(); updatePage(target => { target.textBoxes = target.textBoxes.filter(item => item.id !== id) }) }}
        photoId={photoId} selectPhoto={setPhotoId}
        changePhoto={(id, patch) => updatePage(target => {
          const item = target.photos.find(candidate => candidate.id === id)
          if (item) Object.assign(item, patch)
        })}
        fingerInk={fingerInk} pen={penButtons}
        tool={tool} color={color} width={width} opacity={opacity} zoom={zoom} transform={transform} replaceInk={replaceInk} />
    </div>
  </div>
}

/** The last versions of a page, fewer when its text is very long. Same rule as recentHistory in NotebookScreen.kt. */
function recentHistory(versions) {
  const texts = new Set()
  let size = 0, kept = 0
  for (const version of versions.slice(-80).reverse()) {
    for (const { html = '' } of version.textBoxes || []) if (!texts.has(html)) { texts.add(html); size += html.length }
    if (size >= 6_000_000 && kept) break
    kept += 1
  }
  return versions.slice(-kept)
}

/** Shows another version of a zone, with the caret where the two differ. */
function showVersion(field, html) {
  const before = field.textContent
  field.innerHTML = html
  if (document.activeElement !== field) return
  const after = field.textContent
  let start = 0, end = 0
  while (start < after.length && after[start] === before[start]) start += 1
  while (end < after.length - start && after.at(-1 - end) === before.at(-1 - end)) end += 1
  let rest = after.length - end
  const range = document.createRange()
  range.selectNodeContents(field)
  range.collapse(false)
  const texts = document.createTreeWalker(field, NodeFilter.SHOW_TEXT)
  while (texts.nextNode()) {
    if (rest <= texts.currentNode.length) { range.setStart(texts.currentNode, rest); range.collapse(true); break }
    rest -= texts.currentNode.length
  }
  const selection = window.getSelection()
  selection.removeAllRanges()
  selection.addRange(range)
}

function placeCaret(field, event) {
  field.focus({ preventScroll: true })
  const at = document.caretPositionFromPoint?.(event.clientX, event.clientY)
  const range = at ? document.createRange() : document.caretRangeFromPoint?.(event.clientX, event.clientY)
  if (at) range.setStart(at.offsetNode, at.offset)
  if (!range || !field.contains(range.startContainer)) return
  range.collapse(true)
  const selection = window.getSelection()
  selection.removeAllRanges()
  selection.addRange(range)
}

/** Shows what this pen really sends, and what each signal does. */
function PenSettings({ pen }) {
  const panel = useRef(null)
  const [actions, setActions] = useState(pen.actions)
  const [last, setLast] = useState(null)
  function assign(next) { pen.actions = next; setActions(next); savePenActions(next) }
  useEffect(() => {
    // React 18 only forwards `toggle` for <details>.
    const element = panel.current
    const listen = event => {
      setLast(null)
      pen.listening = event.newState === 'open' ? source => {
        setLast(source)
        if (!(source in pen.actions)) assign({ ...pen.actions, [source]: 'none' })
      } : null
    }
    element.addEventListener('toggle', listen)
    return () => { element.removeEventListener('toggle', listen); pen.listening = null }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pen])
  const sources = [...new Set([...Object.keys(penSources), ...Object.keys(actions)])]
  return <>
    <Tool icon="stylus" label="Gestes du stylet" aria-haspopup="dialog" onClick={event => {
      const rect = event.currentTarget.getBoundingClientRect()
      panel.current.style.top = `${rect.bottom + 5}px`
      panel.current.style.left = `${Math.max(8, Math.min(rect.left, window.innerWidth - 348))}px`
      panel.current.togglePopover()
    }} />
    <div ref={panel} popover="auto" role="dialog" aria-label="Gestes du stylet" className="notebook-settings-panel notebook-pen-panel"
      onContextMenu={event => event.preventDefault()}
      onPointerDown={event => pen.sync(event)} onPointerMove={event => pen.sync(event)} onPointerUp={event => pen.sync(event)}>
      <strong>Tester mon stylet</strong>
      <p>Appuie sur un bouton du stylet, en gardant la pointe posée ici.</p>
      <output className={last ? 'heard' : ''}>{last ? `Signal reçu : ${penSourceName(last)}` : 'En attente d’un signal…'}</output>
      {sources.map(source => <label key={source} className={last === source ? 'heard' : ''}>{penSourceName(source)}
        <select aria-label={`Action : ${penSourceName(source)}`} value={actions[source]} onChange={event => assign({ ...actions, [source]: event.target.value })}>
          {Object.entries(penActions).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </label>)}
      <strong>Mode d’emploi</strong>
      <ul>
        <li>Garde le bouton enfoncé et écris : la gomme ou le surligneur ne dure que ce temps-là.</li>
        <li>Clique sans écrire : l’outil reste choisi, un second clic rend le précédent.</li>
        <li>L’embout gomme efface toujours, sans réglage.</li>
        <li>En mode Clavier, glisse le stylet pour te déplacer et touche une zone pour y écrire.</li>
        <li>Si rien ne s’affiche ici, le navigateur ne reçoit pas ce bouton. Le Focus Pen Pro n’a pas de bouton : pincer, taper deux fois et glisser dessus ne marchent que dans l’application Android.</li>
      </ul>
    </div>
  </>
}

function NotebookPage({ page, paper, mode, editor, sheetHeight, placeText, activeZone, revision, stepHistory, selectZone, updateZone, removeZone, photoId, selectPhoto, changePhoto, fingerInk, pen, tool, color, width, opacity, zoom, transform, replaceInk }) {
  const paperRef = useRef(null)
  const drag = useRef(null)
  const placement = useRef(null)
  const [live, setLive] = useState(null)
  const [previewPhoto, setPreviewPhoto] = useState(null)
  const [draft, setDraft] = useState(null)
  const [zoneHeights, setZoneHeights] = useState({})
  const [baseScale, setBaseScale] = useState(1)
  const scale = baseScale * zoom
  const penPan = useRef(false)
  const gestures = useNotebookScroll(mode === 'ink', transform, () => penPan.current)
  const pageWidth = Math.max(PAGE_WIDTH, page.width || 0)

  useLayoutEffect(() => {
    const viewport = paperRef.current.parentElement
    const measure = () => {
      const { paddingLeft, paddingRight } = getComputedStyle(viewport)
      const factor = Math.max(.1, Math.min(900, viewport.clientWidth - parseFloat(paddingLeft) - parseFloat(paddingRight)) / PAGE_WIDTH)
      setBaseScale(factor)
    }
    const observer = new ResizeObserver(measure)
    observer.observe(viewport)
    measure()
    return () => observer.disconnect()
  }, [])

  const pageHeight = Math.max(PAGE_HEIGHT, page.height || 0, ...page.photos.map(item => {
    const h = item.width / (item.ratio || 1)
    return item.y + (item.rotation % 180 ? (h + item.width) / 2 : h) + 60
  }), ...(page.textBoxes || []).map(zone => zone.y + Math.max(zone.height || 0, zoneHeights[zone.id] || 120) + 60))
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
      if (!event.isPrimary) { placement.current = null; setDraft(null); return }
      event.currentTarget.setPointerCapture(event.pointerId)
      placement.current = { id: event.pointerId, x: event.clientX, y: event.clientY, start: position(event) }
      return
    }
    if (event.pointerType === 'touch' && drag.current?.pointerType === 'pen') return
    const held = event.pointerType === 'pen' ? pen.land() : null
    penPan.current = held === 'pan'
    if (gestures.down(event, () => finishInk(false), true, !fingerInk || held === 'pan')) return
    if ((event.pointerType === 'touch' && !fingerInk) || held === 'pan' || held === 'none') return
    if (!event.isPrimary || (event.button > 0 && event.pointerType !== 'pen')) return
    event.preventDefault()
    event.currentTarget.setPointerCapture(event.pointerId)
    const point = position(event)
    const effectiveTool = event.button === 5 || (event.buttons & 32) ? 'eraser' : held || tool
    const borrowed = effectiveTool !== tool
    const stroke = { id: crypto.randomUUID(), tool: effectiveTool, color: borrowed && effectiveTool === 'highlighter' ? '#ffd334' : color, opacity: borrowed ? defaultInkOpacity(effectiveTool) : opacity, width: width * (effectiveTool === 'highlighter' ? 5 : 1), points: [point] }
    drag.current = { stroke, pointerId: event.pointerId, pointerType: event.pointerType }
    setLive(stroke)
  }

  function zoneArea(event) {
    const { start } = placement.current
    const end = position(event)
    const width = Math.max(MIN_ZONE_WIDTH, Math.abs(end.x - start.x))
    return { x: Math.min(start.x, end.x, pageWidth - width), y: Math.min(start.y, end.y), width, height: Math.max(MIN_ZONE_HEIGHT, Math.abs(end.y - start.y)) }
  }
  const isTap = event => Math.hypot(event.clientX - placement.current.x, event.clientY - placement.current.y) < 6

  function moveInk(event) {
    if (mode === 'place-text') {
      if (placement.current?.id === event.pointerId) setDraft(isTap(event) ? null : zoneArea(event))
      return
    }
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
        height: edges.some(point => point.y > pageHeight - 100) ? Math.ceil(pageHeight + 650) : null,
      })
    }
    const remaining = page.strokes.filter(item => !stroke.points.some(point => hitsStroke(point, item)))
    if (remaining.length !== page.strokes.length) replaceInk(remaining)
  }

  const spacingX = (paper.spacingX || paper.spacing || 28) * scale
  const spacingY = (paper.spacingY || paper.spacing || 28) * scale
  return <div className="notebook-paper" ref={paperRef} data-pattern={paper.kind}
    style={{ '--paper-color': paper.color, '--paper-x': `${spacingX}px`, '--paper-y': `${spacingY}px`, '--page-unit': `${scale}px`, width: pageWidth * scale, minHeight: pageHeight * scale }}
    onPointerDown={event => { if (mode === 'text' && event.target === event.currentTarget) selectZone(null) }}>
    <div className={`notebook-photos ${mode === 'photo' ? 'placing' : ''}`}>
      {page.photos.map(item => {
        const pos = previewPhoto?.id === item.id ? { ...item, ...previewPhoto } : item
        const selected = mode === 'photo' && item.id === photoId
        return <figure key={item.id} className={mode === 'photo' && item.id === photoId ? 'selected' : ''}
          style={{ left: pos.x * scale, top: pos.y * scale, width: pos.width * scale,
            zIndex: item.layer === 'belowText' ? 0 : 2, transform: `rotate(${(Number(item.rotation) || 0) % 360}deg)` }}
          onPointerDown={event => {
            if (mode !== 'photo' || !event.isPrimary) return
            event.currentTarget.setPointerCapture(event.pointerId)
            selectPhoto(item.id)
            drag.current = { photo: item, pointerId: event.pointerId, origin: position(event), current: null,
              resize: !!event.target.closest('.notebook-photo-grip') }
          }}
          onPointerMove={event => {
            const active = drag.current
            if (active?.photo?.id !== item.id || active.pointerId !== event.pointerId) return
            const point = position(event)
            const dx = point.x - active.origin.x, dy = point.y - active.origin.y
            const rotation = (Number(item.rotation) || 0) * Math.PI / 180
            active.current = active.resize
              ? { id: item.id, width: Math.max(100, Math.min(pageWidth - item.x, item.width + dx * Math.cos(rotation) + dy * Math.sin(rotation))) }
              : { id: item.id, x: Math.max(0, Math.min(pageWidth - item.width, item.x + dx)), y: Math.max(0, item.y + dy) }
            setPreviewPhoto(active.current)
          }}
          onPointerUp={event => {
            const active = drag.current
            if (!active?.photo || active.pointerId !== event.pointerId) return
            drag.current = null
            setPreviewPhoto(null)
            if (active.current) changePhoto(item.id, active.current)
          }}
          onPointerCancel={() => { drag.current = null; setPreviewPhoto(null) }}
          onLostPointerCapture={() => { drag.current = null; setPreviewPhoto(null) }}>
          {/^(data:image\/(?:jpeg|png|webp);base64,)/i.test(item.src) && <img src={item.src} decoding="async" draggable="false" alt={item.caption || 'Photo du carnet'} />}
          {item.caption && <figcaption>{item.caption}</figcaption>}
          {selected && <button type="button" className="notebook-photo-grip" title="Redimensionner la photo" aria-label="Redimensionner la photo"
            onKeyDown={event => {
              if (!['ArrowLeft', 'ArrowRight'].includes(event.key)) return
              event.preventDefault()
              changePhoto(item.id, { width: Math.max(100, Math.min(pageWidth - item.x, item.width + (event.key === 'ArrowRight' ? 30 : -30))) })
            }}><Icon name="expand" size={13} /></button>}
        </figure>
      })}
    </div>
    {(page.textBoxes || []).map(zone => <NotebookTextZone key={zone.id} zone={zone} editable={mode === 'text'} selected={activeZone === zone.id} revision={revision} stepHistory={stepHistory}
      scale={scale} onFocus={element => { editor.current = element; if (activeZone !== zone.id) selectZone(zone.id) }}
      onChange={(html, step) => updateZone(zone.id, { html }, step)}
      onDelete={() => { if (window.confirm('Supprimer cette zone de texte ?')) removeZone(zone.id) }}
      pageWidth={pageWidth} onChangeFrame={patch => updateZone(zone.id, patch)}
      onHeight={value => setZoneHeights(old => old[zone.id] === value ? old : { ...old, [zone.id]: value })} />)}
    {draft && <div className="notebook-zone-draft" style={{ left: draft.x * scale, top: draft.y * scale, width: draft.width * scale, height: draft.height * scale }} />}
    <svg aria-hidden="true" className={`notebook-ink ${mode === 'ink' ? 'drawing' : mode === 'place-text' ? 'placing-text' : ''}`} viewBox={`0 0 ${pageWidth} ${pageHeight}`}
      onContextMenu={event => mode === 'ink' && event.preventDefault()}
      onPointerDown={startInk} onPointerMove={moveInk}
      onPointerUp={event => {
        if (mode === 'place-text') {
          if (placement.current?.id !== event.pointerId) return
          const { x, y } = position(event)
          placeText(isTap(event) ? { x: Math.min(x, pageWidth - 360), y, width: 360, height: 90 } : zoneArea(event))
          placement.current = null
          setDraft(null)
        } else if (!gestures.up(event) && drag.current?.pointerId === event.pointerId) finishInk(true)
      }}
      onPointerCancel={event => { placement.current = null; setDraft(null); gestures.up(event); if (drag.current?.pointerId === event.pointerId) finishInk(false) }}>
      {page.strokes.map(stroke => <InkPath key={stroke.id} stroke={stroke} />)}
      {live && <InkPath stroke={live} />}
    </svg>
  </div>
}

const zoneHandles = [[-1, 0, 'à gauche'], [1, 0, 'à droite'], [0, 1, 'en bas'], [-1, 1, 'en bas à gauche'], [1, 1, 'en bas à droite']]

// side -1/1 moves the left/right edge, bottom 1 the lower one; side null moves the whole zone.
function dragZone(from, side, bottom, dx, dy, pageWidth) {
  if (side === null) return { ...from, x: Math.max(0, Math.min(pageWidth - from.width, from.x + dx)), y: Math.max(0, from.y + dy) }
  const right = from.x + from.width
  const x = side < 0 ? Math.max(0, Math.min(right - MIN_ZONE_WIDTH, from.x + dx)) : from.x
  const width = side < 0 ? right - x : side > 0 ? Math.max(MIN_ZONE_WIDTH, Math.min(pageWidth - x, from.width + dx)) : from.width
  return { ...from, x, width, ...(bottom ? { height: Math.max(MIN_ZONE_HEIGHT, from.height + dy) } : {}) }
}

function NotebookTextZone({ zone, editable, selected, revision, stepHistory, scale, pageWidth, onFocus, onChange, onDelete, onChangeFrame, onHeight }) {
  const field = useRef(null)
  const grip = useRef(null)
  const [preview, setPreview] = useState(null)
  const [textHeight, setTextHeight] = useState(MIN_ZONE_HEIGHT)
  const report = useRef(onHeight)
  const shown = useRef(null)
  const word = useRef(0)
  const lines = useRef(null)
  report.current = onHeight
  const frame = preview || zone
  useLayoutEffect(() => {
    const element = field.current
    element.innerHTML = cleanHtml(zone.html)
    shown.current = cleanHtml(element.innerHTML)
    // offsetHeight ignores the transform: it is already in sheet units.
    const measure = () => { setTextHeight(element.offsetHeight); report.current(element.offsetHeight) }
    const observer = new ResizeObserver(measure)
    observer.observe(element)
    measure()
    return () => observer.disconnect()
  }, [])
  useLayoutEffect(() => {
    // The browser owns the text while it is typed: it is only written again when the history moves.
    if (revision && cleanHtml(zone.html) !== shown.current) showVersion(field.current, shown.current = cleanHtml(zone.html))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [revision])
  useEffect(() => {
    // `beforeinput` is not a React event with an inputType: undo from a touch keyboard or the browser's menu.
    const element = field.current
    const listen = event => {
      if (event.inputType !== 'historyUndo' && event.inputType !== 'historyRedo') return
      event.preventDefault()
      latestStep.current(event.inputType === 'historyUndo' ? 'undo' : 'redo')
    }
    element.addEventListener('beforeinput', listen)
    return () => element.removeEventListener('beforeinput', listen)
  }, [])
  const latestStep = useRef(stepHistory)
  latestStep.current = stepHistory
  function changed(event) {
    const html = cleanZone(event.currentTarget, lines)
    if (html === shown.current) return
    shown.current = html
    const { inputType = '', data } = event.nativeEvent
    if (/\s/.test(data || '')) word.current += 1
    onChange(html, /^insert(Text|CompositionText)$/.test(inputType) ? `word${word.current}` : /^delete/.test(inputType) ? 'delete' : '')
  }
  useEffect(() => {
    if (selected && editable) field.current?.focus({ preventScroll: true })
  }, [selected, editable])

  function handle(side, bottom) {
    const stop = commit => () => {
      const done = grip.current?.next
      grip.current = null
      setPreview(null)
      if (commit && done) onChangeFrame(done)
    }
    return {
      onPointerDown: event => {
        event.preventDefault()
        event.stopPropagation()
        event.currentTarget.setPointerCapture(event.pointerId)
        const { x, y, width, height } = zone
        grip.current = { x: event.clientX, y: event.clientY, from: { x, y, width, ...(bottom ? { height: textHeight } : height ? { height } : {}) } }
      },
      onPointerMove: event => {
        const active = grip.current
        if (!active) return
        active.next = dragZone(active.from, side, bottom, (event.clientX - active.x) / scale, (event.clientY - active.y) / scale, pageWidth)
        setPreview(active.next)
      },
      onPointerUp: stop(true), onPointerCancel: stop(false),
    }
  }

  return <section className={`notebook-text-zone ${editable ? 'editable' : ''} ${editable && selected ? 'selected' : ''}`}
    style={{ left: frame.x * scale, top: frame.y * scale, width: frame.width * scale, height: textHeight * scale }}>
    <div ref={field} className="notebook-zone-text" contentEditable={editable} suppressContentEditableWarning role="textbox"
      style={{ width: frame.width, minHeight: frame.height || MIN_ZONE_HEIGHT, transform: `scale(${scale})` }}
      aria-multiline="true" aria-label="Zone de texte" onFocus={event => onFocus(event.currentTarget)}
      onCompositionEnd={event => { const field = event.currentTarget, native = event.nativeEvent; setTimeout(() => typedMarkdown(field, native)) }}
      onKeyDown={event => leaveQuote(event.currentTarget, event)}
      onInput={event => { typedMarkdown(event.currentTarget, event.nativeEvent); changed(event) }}
      onPaste={event => { event.preventDefault(); pasteText(event.clipboardData.getData('text/plain')) }} />
    {editable && selected && <>
      {zoneHandles.map(([side, bottom, label]) => <button key={label} type="button" className="notebook-zone-handle"
        aria-label={`Redimensionner ${label}`} title="Redimensionner"
        style={{ left: `${(side + 1) * 50}%`, top: bottom ? '100%' : '50%', cursor: !side ? 'ns-resize' : !bottom ? 'ew-resize' : side > 0 ? 'nwse-resize' : 'nesw-resize' }}
        {...handle(side, bottom)} />)}
      <div className="notebook-zone-actions" style={frame.y * scale < 44 ? { bottom: 'auto', top: 'calc(100% + 16px)' } : undefined}>
        <button type="button" aria-label="Déplacer la zone de texte" {...handle(null, 0)}>✥ Déplacer</button>
        <button type="button" aria-label="Supprimer la zone de texte" onMouseDown={event => event.preventDefault()} onClick={onDelete}>Supprimer</button>
      </div>
    </>}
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
