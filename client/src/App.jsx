import { useCallback, useEffect, useRef, useState } from 'react'
import { AppProvider } from './context/AppContext'
import { useApp } from './context/useApp'
import * as api from './api'
import { pickNextQuote } from './utils/quoteBag'
import { appPathForState, parseAppPath } from './utils/appRoute'
import AuthScreen from './components/AuthScreen'
import Sidebar from './components/Sidebar'
import Editor from './components/Editor'
import Journal from './components/Journal'
import Timer from './components/Timer'
import InboxPage from './components/InboxPage'
import LifePage from './components/LifePage'
import TodosPage from './components/TodosPage'
import TodoReminder from './components/TodoReminder'
import KnowledgeGraph from './components/KnowledgeGraph'
import HistoricalTimeline from './components/HistoricalTimeline'
import RoadTrips from './components/RoadTrips'
import SocialJournal from './components/SocialJournal'
import PublicArticle from './components/PublicArticle'
import Tutorial from './components/Tutorial'
import SecurityPage from './components/SecurityPage'
import MobileCapturePage from './components/MobileCapturePage'
import DayTemplates from './components/DayTemplates'
import Trash from './components/Trash'
import FilePicker from './components/FilePicker'
import GlobalQuizLauncher from './components/GlobalQuizLauncher'
import RequiredChanges from './components/RequiredChanges'
import ElocutionPage from './components/ElocutionPage'
import Toast from './components/Toast'
import ContextMenu from './components/ContextMenu'
import Modals from './components/Modals'
import Icon from './components/Icons'
import useLens from './utils/useLens'
import CommandCenter from './components/CommandCenter'
import { VIEWS, fileLook } from './utils/features'
import { feel } from './utils/feel'
import useFocusRecovery from './hooks/useFocusRecovery'
import useAppUsageTracker from './hooks/useAppUsageTracker'

export default function App() {
  return (
    <AppProvider>
      <AuthGate />
    </AppProvider>
  )
}

// Garde de confort UX uniquement : elle évite d'afficher l'arbre de
// fichiers avant d'avoir confirmé la session. La vraie protection est
// entièrement côté serveur (middleware requireAuth + filtrage user_id sur
// chaque requête SQL) — contourner ce garde côté client (devtools) ne
// donne accès à rien, puisque le serveur ne fait jamais confiance à ce que
// le client prétend sur son identité, seulement au cookie de session.
function AuthGate() {
  const { currentUser, authChecked, checkSession, theme } = useApp()
  const publicArticleId = getPublicArticleId()

  useEffect(() => { checkSession() }, [])
  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme)
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', theme === 'dark' ? '#0a090e' : '#eae8f2')
  }, [theme])

  if (publicArticleId) return <PublicArticle articleId={publicArticleId} />
  if (!authChecked) return null
  return currentUser ? <AppShell /> : (
    <>
      <AuthScreen />
      <Toast />
    </>
  )
}

function getPublicArticleId() {
  const match = window.location.pathname.match(/^\/articles\/([^/?#]+)/)
  return match ? decodeURIComponent(match[1]) : null
}

function AppShell() {
  const { theme, sidebarOpen, view, currentFile, currentUser, loadTree, openFile, dispatch, contextMenu, hideContextMenu, showFilePicker, showQuizLauncher, articleReadingFocus } = useApp()

  useFocusRecovery()
  useAppUsageTracker(currentUser?.id)
  useAppUrlNavigation({ view, currentFile, openFile, dispatch })

  useEffect(() => {
    loadTree()
    const timer = setInterval(loadTree, 30000)
    return () => clearInterval(timer)
  }, [loadTree])

  useEffect(() => {
    const root = document.documentElement
    const syncViewport = () => {
      const visual = window.visualViewport
      const height = visual?.height || window.innerHeight
      root.style.setProperty('--app-height', `${height}px`)
      root.classList.toggle('keyboard-open', Boolean(visual && visual.height < window.innerHeight - 120))
    }

    syncViewport()
    window.addEventListener('resize', syncViewport)
    window.visualViewport?.addEventListener('resize', syncViewport)
    window.visualViewport?.addEventListener('scroll', syncViewport)
    return () => {
      window.removeEventListener('resize', syncViewport)
      window.visualViewport?.removeEventListener('resize', syncViewport)
      window.visualViewport?.removeEventListener('scroll', syncViewport)
      root.classList.remove('keyboard-open')
    }
  }, [])

  useEffect(() => {
    if (!contextMenu) return
    const handler = () => hideContextMenu()
    document.addEventListener('click', handler, { once: true })
    return () => document.removeEventListener('click', handler)
  }, [contextMenu, hideContextMenu])

  return (
    <div className={`app-shell ${sidebarOpen ? 'sidebar-open' : 'sidebar-closed'} ${articleReadingFocus ? 'article-reading-focus' : ''}`}>
      <Sidebar />

      <main className="main-pane">
        {!articleReadingFocus && <FileTabs />}

        {view === 'timer' ? (
          <Timer />
        ) : view === 'journal' ? (
          <Journal />
        ) : view === 'inbox' ? (
          <InboxPage />
        ) : view === 'life' ? (
          <LifePage />
        ) : view === 'todos' ? (
          <TodosPage section="tasks" />
        ) : view === 'agenda' ? (
          <TodosPage section="agenda" />
        ) : view === 'life-grid' ? (
          <TodosPage section="life" />
        ) : view === 'knowledge-graph' ? (
          <KnowledgeGraph />
        ) : view === 'timeline' ? (
          <HistoricalTimeline />
        ) : view === 'elocution' ? (
          <ElocutionPage />
        ) : view === 'roadtrips' ? (
          <RoadTrips />
        ) : view === 'social-journal' ? (
          <SocialJournal />
        ) : view === 'tutorial' ? (
          <Tutorial />
        ) : view === 'security' ? (
          <SecurityPage />
        ) : view === 'required-changes' ? (
          <RequiredChanges />
        ) : view === 'mobile-capture' ? (
          <MobileCapturePage />
        ) : view === 'day-templates' ? (
          <DayTemplates />
        ) : view === 'trash' ? (
          <Trash />
        ) : currentFile ? (
          <Editor />
        ) : (
          <Welcome />
        )}
      </main>

      {showFilePicker && <FilePicker />}
      {showQuizLauncher && <GlobalQuizLauncher />}
      <CommandCenter />
      <TodoReminder />

      <MobileNav />
      <Toast />
      <ContextMenu />
      <Modals />
    </div>
  )
}

function FileTabs() {
  const { tabs, viewTabs, view, openFileId, openFile, closeTab, closeViewTab, closeAllTabs, showContextMenu, dispatch } = useApp()

  if (!tabs.length && !viewTabs.length) return null

  const openTabMenu = (event) => {
    event.preventDefault()
    event.stopPropagation()
    const rect = event.currentTarget.getBoundingClientRect()
    showContextMenu(rect.right - 8, rect.bottom + 4, [
      { icon: 'close', label: 'Tout fermer', danger: true, action: closeAllTabs },
    ])
  }

  return (
    <div className="file-tabs" role="tablist" aria-label="Fichiers ouverts">
      <div className="file-tabs-scroll">
        {tabs.map(tab => (
          <div
            key={tab.id}
            role="tab"
            aria-selected={view === 'editor' && tab.id === openFileId}
            className={`file-tab hue-${fileLook(tab).hue} ${view === 'editor' && tab.id === openFileId ? 'active' : ''}`}
            title={tab.name}
          >
            <button
              type="button"
              className="file-tab-main"
              onClick={() => openFile(tab.id)}
            >
              <Icon name={fileLook(tab).icon} size={15} />
              <span>{formatTabName(tab.name)}</span>
            </button>
            <button
              type="button"
              className="file-tab-close"
              title="Fermer l'onglet"
              onClick={(event) => {
                event.preventDefault()
                event.stopPropagation()
                closeTab(tab.id)
              }}
            >
              <Icon name="close" size={12} />
            </button>
          </div>
        ))}
        {viewTabs.map(viewKey => {
          const viewTab = VIEWS[viewKey] || { label: viewKey, icon: 'compass', hue: 'tool' }
          return (
            <div
              key={`view:${viewKey}`}
              role="tab"
              aria-selected={view === viewKey}
              className={`file-tab view-tab hue-${viewTab.hue} ${view === viewKey ? 'active' : ''}`}
              title={viewTab.label}
            >
              <button
                type="button"
                className="file-tab-main"
                onClick={() => dispatch({ type: 'SET_VIEW', payload: viewKey })}
              >
                <Icon name={viewTab.icon} size={15} />
                <span>{viewTab.label}</span>
              </button>
              <button
                type="button"
                className="file-tab-close"
                title="Fermer l'onglet"
                onClick={(event) => {
                  event.preventDefault()
                  event.stopPropagation()
                  closeViewTab(viewKey)
                }}
              >
                <Icon name="close" size={12} />
              </button>
            </div>
          )
        })}
      </div>
      <button
        type="button"
        className="file-tabs-menu"
        title="Options des onglets"
        aria-label="Options des onglets"
        onMouseDown={(event) => event.stopPropagation()}
        onClick={openTabMenu}
      >
        <Icon name="more" size={18} />
      </button>
    </div>
  )
}

function useAppUrlNavigation({ view, currentFile, openFile, dispatch }) {
  const [hydrated, setHydrated] = useState(false)
  const applyingPathRef = useRef(null)
  const initialRouteAppliedRef = useRef(false)
  const routeRequestRef = useRef(0)

  const applyRoute = useCallback(async (route) => {
    const requestId = ++routeRequestRef.current
    applyingPathRef.current = route.path

    if (route.kind === 'file') {
      const openedFile = await openFile(route.fileId)
      if (requestId !== routeRequestRef.current) return
      if (openedFile === null) {
        applyingPathRef.current = '/app'
        window.history.replaceState(null, '', '/app')
        dispatch({ type: 'CLEAR_OPEN_FILE' })
        dispatch({ type: 'SET_VIEW', payload: 'editor' })
      }
    } else if (route.kind === 'view') {
      dispatch({ type: 'SET_VIEW', payload: route.view })
    } else {
      dispatch({ type: 'CLEAR_OPEN_FILE' })
      dispatch({ type: 'SET_VIEW', payload: 'editor' })
    }

    setHydrated(true)
  }, [dispatch, openFile])

  useEffect(() => {
    if (!initialRouteAppliedRef.current) {
      initialRouteAppliedRef.current = true
      applyRoute(parseAppPath(window.location.pathname))
    }

    const handlePopState = () => applyRoute(parseAppPath(window.location.pathname))
    window.addEventListener('popstate', handlePopState)
    return () => window.removeEventListener('popstate', handlePopState)
  }, [applyRoute])

  useEffect(() => {
    if (!hydrated) return

    const targetPath = appPathForState(view, currentFile?.id)
    if (applyingPathRef.current) {
      if (targetPath !== applyingPathRef.current) return
      if (window.location.pathname !== targetPath) {
        window.history.replaceState(null, '', targetPath)
      }
      applyingPathRef.current = null
      return
    }

    if (window.location.pathname !== targetPath) {
      window.history.pushState(null, '', targetPath)
    }
  }, [currentFile?.id, hydrated, view])
}

function formatTabName(name) {
  return String(name || 'Sans titre').replace(/\.(md|json|xlsx)$/i, '')
}

function MobileNav() {
  const { dispatch, view, sidebarOpen, featuresOpen, showQuizLauncher } = useApp()
  const dock = useRef(null)
  useLens(dock)
  const items = [
    {
      key: 'social', label: 'Articles', icon: 'newspaper',
      active: view === 'social-journal' && !sidebarOpen && !showQuizLauncher,
      action: () => dispatch({ type: 'SET_VIEW', payload: 'social-journal' }),
    },
    {
      key: 'files', label: 'Fichiers', icon: 'folder',
      active: sidebarOpen && !featuresOpen && !showQuizLauncher,
      action: () => dispatch({ type: 'TOGGLE_MOBILE_SIDEBAR_MODE', payload: 'files' }),
    },
    {
      key: 'review', label: 'Réviser', icon: 'review',
      active: showQuizLauncher,
      action: () => dispatch({ type: 'TOGGLE_QUIZ_LAUNCHER' }),
    },
    {
      key: 'capture', label: 'Capturer', icon: 'idea',
      active: view === 'mobile-capture' && !sidebarOpen && !showQuizLauncher,
      action: () => dispatch({ type: 'SET_VIEW', payload: 'mobile-capture' }),
    },
  ]

  return (
    <nav className="mobile-nav" aria-label="Navigation mobile">
      <div ref={dock} className="mobile-dock glass">{items.map(item => (
        <button
          key={item.key}
          type="button"
          className={`mobile-nav-btn ${item.active ? 'active' : ''}`}
          onClick={() => { feel('tap'); item.action() }}
        >
          <span className="mobile-nav-icon"><Icon name={item.icon} size={23} /></span>
          <span>{item.label}</span>
        </button>
      ))}</div>
      <button type="button" className={`mobile-search glass ${featuresOpen ? 'active' : ''}`} aria-label="Rechercher et toutes les fonctions"
        onClick={() => { feel('tap'); dispatch({ type: 'SET_FEATURES_OPEN', payload: !featuresOpen }) }}><Icon name="search" size={23} /></button>
    </nav>
  )
}

function Welcome() {
  const { openJournalToday, showModal, dispatch, currentUser } = useApp()
  const now = new Date()
  const hour = now.getHours()
  const greeting = hour < 5 || hour >= 18 ? 'Bonsoir' : 'Bonjour'
  const starts = [
    { icon: 'file', hue: 'write', label: 'Nouvelle note', action: () => showModal('new-file', {}) },
    { icon: 'notebook', hue: 'connect', label: 'Nouveau carnet', action: () => showModal('new-notebook', {}) },
    { icon: 'journal', hue: 'plan', label: 'Journal du jour', action: openJournalToday },
    { icon: 'review', hue: 'learn', label: 'Réviser', action: () => dispatch({ type: 'TOGGLE_QUIZ_LAUNCHER' }) },
  ]
  return (
    <div className="welcome home">
      <div className="home-inner">
        <p className="home-date">{now.toLocaleDateString('fr-FR', { weekday: 'long', day: 'numeric', month: 'long' })}</p>
        <h1>{greeting}{currentUser?.username ? ` ${currentUser.username}` : ''}</h1>
        <button type="button" className="home-search" onClick={() => dispatch({ type: 'SET_FEATURES_OPEN', payload: true })}>
          <Icon name="search" size={20} /><span>Chercher une note, une page, une action</span><kbd>Ctrl K</kbd>
        </button>
        <div className="home-starts">
          {starts.map(start => (
            <button key={start.label} type="button" className={`home-start hue-${start.hue}`} onClick={start.action}>
              <Icon name={start.icon} size={28} /><span>{start.label}</span>
            </button>
          ))}
        </div>
        <WelcomeQuote />
        <div className="home-links">
          <button type="button" onClick={() => dispatch({ type: 'SET_VIEW', payload: 'tutorial' })}>Découvrir les fonctionnalités</button>
          <a href="/download/android">Télécharger l’app Android</a>
        </div>
      </div>
    </div>
  )
}

// Citation du jour : une nouvelle à chaque chargement de l'accueil, via un
// sac mélangé (pas de répétition avant d'avoir tout vu). Le bouton ↻ en tire
// une autre sans recharger la page.
function WelcomeQuote() {
  const [quotes, setQuotes] = useState(null) // null = pas encore chargé
  const [quote, setQuote] = useState(null)

  useEffect(() => {
    let cancelled = false
    api.getQuotes()
      .then(rows => {
        if (cancelled) return
        const list = Array.isArray(rows) ? rows : []
        setQuotes(list)
        setQuote(pickNextQuote(list))
      })
      .catch(() => { if (!cancelled) setQuotes([]) })
    return () => { cancelled = true }
  }, [])

  if (!quote) return null

  const attribution = [quote.author, quote.source].filter(Boolean).join(' — ')
  const canRotate = Array.isArray(quotes) && quotes.length > 1

  return (
    <figure className="welcome-quote">
      <blockquote>{quote.quote}</blockquote>
      <figcaption>
        {attribution && <cite>{attribution}</cite>}
        {canRotate && (
          <button
            type="button"
            className="welcome-quote-refresh"
            title="Une autre citation"
            aria-label="Une autre citation"
            onClick={() => setQuote(pickNextQuote(quotes))}
          >
            <Icon name="refresh" size={14} />
          </button>
        )}
      </figcaption>
    </figure>
  )
}
