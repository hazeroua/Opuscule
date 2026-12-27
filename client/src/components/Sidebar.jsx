import { useState, useCallback } from 'react'
import { useApp } from '../context/useApp'
import { CREATABLE } from '../utils/features'
import FileTree from './FileTree'
import Icon from './Icons'
import Logo from './Logo'

export default function Sidebar() {
  const {
    tree, theme, sidebarOpen, featuresOpen, showQuizLauncher, currentUser, currentFile, toast,
    dispatch, showModal, showContextMenu, view, batchTrashFiles,
  } = useApp()
  const [selectionMode, setSelectionMode] = useState(false)
  const [selectedIds, setSelectedIds] = useState(() => new Set())

  const toggleSelected = useCallback((id) => {
    setSelectedIds(current => {
      const next = new Set(current)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      return next
    })
  }, [])

  const toggleSelectionMode = useCallback(() => {
    setSelectionMode(current => !current)
    setSelectedIds(new Set())
  }, [])

  const selectAllOwned = useCallback(() => {
    setSelectedIds(new Set(collectOwnedIds(tree)))
  }, [tree])

  const trashSelection = useCallback(async () => {
    const ids = [...selectedIds]
    if (!ids.length) return
    if (!window.confirm(`Mettre ${ids.length} élément(s) sélectionné(s) à la corbeille ?\n\nIls pourront être restaurés pendant 30 jours.`)) return
    try {
      const result = await batchTrashFiles(ids)
      toast(`${result.selected} élément(s) placé(s) dans la corbeille`, 'success', 'remove')
      setSelectedIds(new Set())
      setSelectionMode(false)
    } catch (error) {
      toast(error.message, 'error')
    }
  }, [batchTrashFiles, selectedIds, toast])

  const creations = CREATABLE.map(item => ({ icon: item.icon, hue: item.hue, label: item.label, action: () => showModal(item.modal, {}) }))

  const openCreateMenu = event => {
    event.stopPropagation()
    const rect = event.currentTarget.getBoundingClientRect()
    showContextMenu(rect.left, rect.bottom + 6, creations)
  }

  const handleAreaContextMenu = event => {
    event.preventDefault()
    showContextMenu(event.clientX, event.clientY, [
      ...creations,
      { separator: true },
      { icon: 'download', label: 'Exporter', action: () => showModal('export-vault', {}) },
    ])
  }

  const goHome = () => {
    dispatch({ type: 'CLEAR_OPEN_FILE' })
    dispatch({ type: 'SET_VIEW', payload: 'editor' })
  }
  const openView = payload => () => dispatch({ type: 'SET_VIEW', payload })
  const openCommands = () => dispatch({ type: 'SET_FEATURES_OPEN', payload: !featuresOpen })

  const places = [
    { icon: 'home', label: 'Accueil', active: view === 'editor' && !currentFile && !showQuizLauncher, action: goHome },
    { icon: 'calendar', label: 'Agenda', active: view === 'agenda' && !showQuizLauncher, action: openView('agenda') },
    { icon: 'review', label: 'Réviser', active: showQuizLauncher, action: () => dispatch({ type: 'TOGGLE_QUIZ_LAUNCHER' }) },
    { icon: 'newspaper', label: 'Articles', active: view === 'social-journal' && !showQuizLauncher, action: openView('social-journal') },
    { icon: 'grid', label: 'Toutes les fonctions', active: featuresOpen, action: openCommands },
  ]
  const darkTheme = theme === 'dark'

  return (
    <aside className={`sidebar glass ${sidebarOpen ? '' : 'rail'}`} aria-label="Navigation">
      <div className="sidebar-header">
        <button type="button" className="sidebar-brand" onClick={goHome} title="Accueil d’Opuscule">
          <Logo size={26} /><span>Opuscule</span>
        </button>
        <button type="button" className="icon-btn sidebar-collapse" onClick={() => dispatch({ type: 'TOGGLE_SIDEBAR' })}
          title={sidebarOpen ? 'Réduire la barre latérale' : 'Déployer la barre latérale'} aria-label={sidebarOpen ? 'Réduire la barre latérale' : 'Déployer la barre latérale'}>
          <Icon name="sidebar" size={18} />
        </button>
      </div>

      <div className="sidebar-quick">
        <button type="button" className="sidebar-create" onClick={openCreateMenu} title="Créer" aria-label="Créer"><Icon name="plus" size={16} /><span>Créer</span></button>
        <button type="button" className="sidebar-find" onClick={openCommands} title="Rechercher (Ctrl+K)" aria-label="Rechercher">
          <Icon name="search" size={16} /><span>Rechercher</span><kbd>Ctrl K</kbd>
        </button>
      </div>

      <nav className="sidebar-places" aria-label="Pages principales">
        {places.map(place => (
          <button key={place.label} type="button" className={`sidebar-place ${place.active ? 'active' : ''}`} onClick={place.action} title={place.label} aria-current={place.active ? 'page' : undefined}>
            <Icon name={place.icon} size={18} /><span>{place.label}</span>
          </button>
        ))}
      </nav>

      <div className="sidebar-content" onContextMenu={handleAreaContextMenu}>
        <div className="file-section-label file-section-heading">
          <span>Mes fichiers</span>
          <button type="button" className={`file-selection-button ${selectionMode ? 'active' : ''}`} onClick={toggleSelectionMode}>
            {selectionMode ? 'Annuler' : 'Sélectionner'}
          </button>
        </div>
        {selectionMode && (
          <div className="batch-actions" role="toolbar" aria-label="Actions groupées">
            <span>{selectedIds.size} sélectionné(s)</span>
            <button type="button" onClick={selectAllOwned}>Tout</button>
            <button type="button" className="danger" disabled={selectedIds.size === 0} onClick={trashSelection}>Corbeille</button>
          </div>
        )}
        <FileTree
          nodes={tree.filter(node => !node.shared_root)}
          selectionMode={selectionMode}
          selectedIds={selectedIds}
          onToggleSelected={toggleSelected}
        />
        {tree.some(node => node.shared_root) && (
          <>
            <div className="file-section-label shared"><Icon name="cloud" size={14} /> Partagés avec moi</div>
            <FileTree nodes={tree.filter(node => node.shared_root)} />
          </>
        )}
      </div>

      <div className="sidebar-footer">
        <button type="button" className="sidebar-account" onClick={() => showModal('account', {})} title="Compte">
          <span className="avatar">{(currentUser?.username || '?').slice(0, 1).toUpperCase()}</span><span>{currentUser?.username}</span>
        </button>
        <button type="button" className={`icon-btn ${view === 'trash' ? 'active' : ''}`} title="Corbeille" aria-label="Corbeille" onClick={openView('trash')}><Icon name="trash" size={17} /></button>
        <button type="button" className="icon-btn" title={darkTheme ? 'Thème clair' : 'Thème sombre'} aria-label={darkTheme ? 'Thème clair' : 'Thème sombre'}
          onClick={() => dispatch({ type: 'SET_THEME', payload: darkTheme ? 'light' : 'dark' })}><Icon name={darkTheme ? 'sun' : 'moon'} size={17} /></button>
      </div>
    </aside>
  )
}

function collectOwnedIds(nodes) {
  return nodes.flatMap(node => [
    ...(node.is_owner !== false && !node.is_locked ? [node.id] : []),
    ...collectOwnedIds(node.children || []),
  ])
}
