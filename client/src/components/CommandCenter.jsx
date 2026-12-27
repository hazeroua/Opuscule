import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useApp } from '../context/useApp'
import * as api from '../api'
import { fileLook, matchFeatures, useFeatures } from '../utils/features'
import useLens from '../utils/useLens'
import Icon from './Icons'

/** Une seule surface pour tout trouver : fichiers, pages et actions. Ctrl+K, ou la loupe. */
export default function CommandCenter() {
  const { featuresOpen, dispatch, openFile, loadTree, toast } = useApp()
  const [query, setQuery] = useState('')
  const [files, setFiles] = useState([])
  const [cursor, setCursor] = useState(0)
  const importInput = useRef(null)
  const list = useRef(null)
  const surface = useRef(null)
  useLens(surface, featuresOpen)
  const importVault = useCallback(() => importInput.current?.click(), [])
  const groups = useFeatures({ importVault })
  const close = useCallback(() => dispatch({ type: 'SET_FEATURES_OPEN', payload: false }), [dispatch])

  useEffect(() => {
    const shortcut = event => {
      if (!(event.ctrlKey || event.metaKey) || event.altKey || event.shiftKey || event.key.toLowerCase() !== 'k') return
      event.preventDefault()
      dispatch({ type: 'SET_FEATURES_OPEN', payload: !featuresOpen })
    }
    window.addEventListener('keydown', shortcut)
    return () => window.removeEventListener('keydown', shortcut)
  }, [dispatch, featuresOpen])

  useEffect(() => { if (!featuresOpen) { setQuery(''); setFiles([]) } }, [featuresOpen])

  useEffect(() => {
    setCursor(0)
    const text = query.trim()
    if (text.length < 2) { setFiles([]); return undefined }
    let current = true
    const timer = setTimeout(() => {
      api.searchFiles(text).then(found => { if (current) setFiles(found) }).catch(error => { if (current) toast(error.message, 'error') })
    }, 140)
    return () => { current = false; clearTimeout(timer) }
  }, [query, toast])

  const actions = useMemo(() => matchFeatures(groups, query), [groups, query])
  const searching = query.trim().length > 0
  const results = searching ? [
    ...actions.map(item => ({ ...item, id: `action-${item.key}` })),
    ...files.slice(0, 40).map(file => ({ id: file.id, label: file.name.replace(/\.(md|json|xlsx)$/i, ''), detail: /\.md$/i.test(file.name) && !/\S{60}/.test(file.excerpt || '') ? file.excerpt : '', ...fileLook(file), run: () => openFile(file.id) })),
  ] : groups.flatMap(group => group.items)

  const run = item => { close(); item.run() }
  const move = event => {
    if (event.key === 'Escape') { event.preventDefault(); close(); return }
    if (event.key === 'Enter' && results[cursor]) { event.preventDefault(); run(results[cursor]); return }
    const step = { ArrowDown: 1, ArrowUp: -1 }[event.key]
    if (!step || !results.length) return
    event.preventDefault()
    const next = (cursor + step + results.length) % results.length
    setCursor(next)
    list.current?.querySelectorAll('[data-command]')[next]?.scrollIntoView({ block: 'nearest' })
  }

  const handleImport = async event => {
    const file = event.target.files[0]
    event.target.value = ''
    if (!file) return
    toast('Import en cours…', 'info')
    try {
      let result
      try {
        result = await api.importObsidian(file, 'overwrite')
      } catch (error) {
        if (error.code !== 'VAULT_PASSWORD_REQUIRED_FOR_IMPORT') throw error
        const password = window.prompt('Ce ZIP contient des dossiers chiffrés. Mot de passe du coffre :')
        if (!password) throw new Error('Import annulé : mot de passe du coffre requis')
        result = await api.importObsidian(file, 'overwrite', password)
      }
      await loadTree()
      toast(`Import terminé : ${result.report.imported} fichiers, ${result.report.linksResolved} liens résolus`)
    } catch (error) { toast(error.message, 'error') }
  }

  let index = -1
  const tile = item => {
    index += 1
    const position = index
    return (
      <button key={item.key} type="button" data-command className={`command-tile hue-${item.hue} ${item.active ? 'active' : ''} ${cursor === position ? 'at-cursor' : ''}`}
        onMouseEnter={() => setCursor(position)} onClick={() => run(item)}>
        <span className="hue-chip"><Icon name={item.icon} size={20} /></span>
        <span>{item.label}</span>
      </button>
    )
  }

  return <>
    <input ref={importInput} type="file" accept=".zip" hidden onChange={handleImport} />
    {featuresOpen && (
      <div className="command-overlay" data-focus-layer onMouseDown={event => { if (event.target === event.currentTarget) close() }}>
        <section ref={surface} className="command-center glass" role="dialog" aria-modal="true" aria-label="Rechercher et tout faire" onKeyDown={move}>
          <label className="command-field">
            <Icon name="search" size={20} />
            <input autoFocus={!matchMedia('(pointer: coarse)').matches} value={query} onChange={event => setQuery(event.target.value)} placeholder="Chercher une note, une page, une action"
              aria-label="Chercher une note, une page ou une action" enterKeyHint="go" autoComplete="off" spellCheck="false" />
            <button type="button" className="icon-btn" title="Fermer" aria-label="Fermer" onClick={close}><Icon name="close" size={16} /></button>
          </label>
          <div className="command-results" ref={list}>
            {!searching && groups.map(group => (
              <section key={group.title} className="command-group">
                <h3>{group.title}</h3>
                <div className="command-grid">{group.items.map(tile)}</div>
              </section>
            ))}
            {searching && results.map((item, position) => (
              <button key={item.id} type="button" data-command className={`command-row hue-${item.hue} ${cursor === position ? 'at-cursor' : ''}`}
                onMouseEnter={() => setCursor(position)} onClick={() => run(item)}>
                <span className="hue-chip"><Icon name={item.icon} size={18} /></span>
                <span className="command-row-text"><strong>{item.label}</strong>{item.detail && <small>{item.detail}</small>}</span>
              </button>
            ))}
            {searching && !results.length && <p className="command-empty">Rien ne correspond à « {query.trim()} ».</p>}
          </div>
        </section>
      </div>
    )}
  </>
}
