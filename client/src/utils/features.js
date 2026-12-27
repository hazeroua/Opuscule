import { useMemo } from 'react'
import { useApp } from '../context/useApp'
import { canVibrate, setFeel, useFeel } from './feel'

/** Chaque famille a sa couleur (voir --hue-* dans design.css) : elle est la même partout. */
export const FILE_KINDS = {
  note: { icon: 'file', hue: 'write' },
  notebook: { icon: 'notebook', hue: 'write' },
  graph: { icon: 'graph', hue: 'connect' },
  'actor-network': { icon: 'actors', hue: 'connect' },
  questionnaire: { icon: 'question', hue: 'learn' },
  definitions: { icon: 'book', hue: 'learn' },
  spreadsheet: { icon: 'spreadsheet', hue: 'plan' },
}

export function fileLook({ kind, name = '' }) {
  return FILE_KINDS[kind] || (/\.xlsx$/i.test(name) ? FILE_KINDS.spreadsheet : /\.json$/i.test(name) ? { icon: 'code', hue: 'tool' } : FILE_KINDS.note)
}

export const CREATABLE = [
  { icon: 'file', hue: 'write', label: 'Note', modal: 'new-file', words: 'markdown fichier texte' },
  { icon: 'notebook', hue: 'write', label: 'Carnet', modal: 'new-notebook', words: 'stylet dessin cahier' },
  { icon: 'graph', hue: 'connect', label: 'Graphe d’idées', modal: 'new-graph', words: 'carte mentale' },
  { icon: 'actors', hue: 'connect', label: 'Réseau d’acteurs', modal: 'new-actor-network', words: 'relations personnes' },
  { icon: 'question', hue: 'learn', label: 'Questionnaire', modal: 'new-questionnaire', words: 'quiz qcm' },
  { icon: 'book', hue: 'learn', label: 'Définitions', modal: 'new-definitions', words: 'vocabulaire mots' },
  { icon: 'spreadsheet', hue: 'plan', label: 'Tableur', modal: 'new-spreadsheet', words: 'excel xlsx tableau' },
  { icon: 'folder', hue: 'tool', label: 'Dossier', modal: 'new-folder', words: 'ranger' },
]

export const VIEWS = {
  journal: { label: 'Journal', icon: 'journal', hue: 'write' },
  inbox: { label: 'Boîte à idées', icon: 'idea', hue: 'write' },
  life: { label: 'Citations', icon: 'quote', hue: 'write' },
  'mobile-capture': { label: 'Capturer', icon: 'stylus', hue: 'write' },
  'required-changes': { label: 'À modifier', icon: 'edit', hue: 'learn' },
  elocution: { label: 'Élocution', icon: 'mic', hue: 'learn' },
  todos: { label: 'Tâches', icon: 'listCheck', hue: 'plan' },
  agenda: { label: 'Agenda', icon: 'calendar', hue: 'plan' },
  'day-templates': { label: 'Journées types', icon: 'clock', hue: 'plan' },
  timer: { label: 'Focus', icon: 'timer', hue: 'plan' },
  'life-grid': { label: 'Vie perso', icon: 'life', hue: 'plan' },
  'knowledge-graph': { label: 'Base de liens', icon: 'database', hue: 'connect' },
  timeline: { label: 'Frise historique', icon: 'timeline', hue: 'connect' },
  roadtrips: { label: 'Carnet de voyage', icon: 'map', hue: 'connect' },
  'social-journal': { label: 'Articles', icon: 'newspaper', hue: 'share' },
  tutorial: { label: 'Aide', icon: 'help', hue: 'tool' },
  security: { label: 'Sécurité', icon: 'shield', hue: 'tool' },
  trash: { label: 'Corbeille', icon: 'trash', hue: 'tool' },
}

export function useFeatures({ importVault }) {
  const { sound, haptic } = useFeel()
  const { view, theme, showQuizLauncher, dispatch, showModal, openJournalToday } = useApp()
  return useMemo(() => {
    const open = (key, words = '') => ({
      ...VIEWS[key], key, words, active: view === key && !showQuizLauncher,
      run: () => dispatch({ type: 'SET_VIEW', payload: key }),
    })
    return [
      { title: 'Créer', items: CREATABLE.map(item => ({ ...item, key: item.modal, words: `créer nouveau ${item.words}`, run: () => showModal(item.modal, {}) })) },
      { title: 'Écrire', items: [
        { ...open('journal', 'aujourd’hui quotidien'), run: openJournalToday },
        open('inbox', 'ressources liens inbox'), open('life', 'fact check auteur'), open('mobile-capture', 'capture rapide'),
      ] },
      { title: 'Apprendre', items: [
        { key: 'review', label: 'Réviser', icon: 'review', hue: 'learn', words: 'quiz cartes', active: showQuizLauncher, run: () => dispatch({ type: 'TOGGLE_QUIZ_LAUNCHER' }) },
        open('required-changes', 'questions corriger'), open('elocution', 'parler voix enregistrement'),
      ] },
      { title: 'S’organiser', items: [
        open('todos', 'todo'), open('agenda', 'calendrier habitudes'), open('day-templates', 'horaires'), open('timer', 'chronomètre temps'), open('life-grid', 'semaines mois'),
      ] },
      { title: 'Relier et partager', items: [
        open('knowledge-graph', 'graphe connaissances'), open('timeline', 'histoire dates'), open('roadtrips', 'road trip carte photos'), open('social-journal', 'journal public publier'),
      ] },
      { title: 'Opuscule', items: [
        { key: 'copy', label: 'Copier des notes', icon: 'copy', hue: 'tool', words: 'récapitulatif prompt', run: () => dispatch({ type: 'TOGGLE_FILE_PICKER' }) },
        { key: 'export', label: 'Exporter', icon: 'download', hue: 'tool', words: 'zip obsidian sauvegarde', run: () => showModal('export-vault', {}) },
        { key: 'import', label: 'Importer', icon: 'upload', hue: 'tool', words: 'zip obsidian', run: importVault },
        { key: 'theme', label: theme === 'dark' ? 'Thème clair' : 'Thème sombre', icon: theme === 'dark' ? 'sun' : 'moon', hue: 'tool', words: 'apparence', run: () => dispatch({ type: 'SET_THEME', payload: theme === 'dark' ? 'light' : 'dark' }) },
        { key: 'sound', label: sound ? 'Couper les sons' : 'Activer les sons', icon: sound ? 'soundOff' : 'sound', hue: 'tool', words: 'son audio muet silence bruit', run: () => setFeel({ sound: !sound }) },
        ...(canVibrate ? [{ key: 'haptic', label: haptic ? 'Couper les vibrations' : 'Activer les vibrations', icon: 'phone', hue: 'tool', words: 'vibration haptique retour tactile', run: () => setFeel({ haptic: !haptic }) }] : []),
        { key: 'apk', label: 'App Android', icon: 'phone', hue: 'tool', words: 'apk télécharger tablette', run: () => { window.location.href = '/download/android' } },
        { key: 'account', label: 'Compte', icon: 'user', hue: 'tool', words: 'mot de passe déconnexion', run: () => showModal('account', {}) },
        open('trash', 'supprimés restaurer'), open('security', 'chiffrement'), open('tutorial', 'tutoriel fonctionnalités'),
      ] },
    ]
  }, [dispatch, haptic, importVault, openJournalToday, showModal, showQuizLauncher, sound, theme, view])
}

const plain = text => String(text || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/’/g, "'").toLowerCase()

/** Actions dont le nom ou les mots proches contiennent chaque terme cherché, les noms d'abord. */
export function matchFeatures(groups, query) {
  const terms = plain(query).split(/\s+/).filter(Boolean)
  if (!terms.length) return []
  return groups.flatMap(group => group.items)
    .filter(item => terms.every(term => plain(`${item.label} ${item.words}`).includes(term)))
    .sort((a, b) => plain(b.label).startsWith(terms[0]) - plain(a.label).startsWith(terms[0]))
}
