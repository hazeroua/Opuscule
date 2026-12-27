// Buttons and gestures of a pen. Same rules as NotebookPenButtons.kt on Android:
// held, a tool lasts while the button is down; clicked, it stays until the next click.
export const penActions = {
  none: 'Rien', eraser: 'Gomme', highlighter: 'Surligneur', pan: 'Déplacer la feuille', undo: 'Annuler', redo: 'Rétablir',
  next: 'Page suivante', previous: 'Page précédente', keyboard: 'Stylet ⇄ Clavier',
}
const heldActions = ['eraser', 'highlighter', 'pan']
export const penSources = { primary: 'Bouton du bas', secondary: 'Bouton du haut' }
const defaults = { primary: 'highlighter', secondary: 'eraser' }
const STORAGE = 'opuscule-pen-actions'

export function loadPenActions() {
  try { return { ...defaults, ...JSON.parse(localStorage.getItem(STORAGE)) } } catch { return { ...defaults } }
}
export function savePenActions(actions) {
  try { localStorage.setItem(STORAGE, JSON.stringify(actions)) } catch { /* stockage indisponible */ }
}

/** Keys a pen may send. Ordinary typing keys are never taken. */
export function penKey(event) {
  if (event.ctrlKey || event.metaKey || event.altKey) return null
  if (event.key.length === 1 || /^(Enter|Tab|Backspace|Delete|Escape|Shift|Control|Alt|AltGraph|Meta|CapsLock|Dead|Process|Arrow.*|Home|End|Audio.*|GoBack|BrowserBack)$/.test(event.key)) return null
  if (event.key === 'Unidentified') return event.keyCode && event.keyCode !== 229 ? `key:${event.keyCode}` : null
  return `key:${event.key}`
}
export const penSourceName = source => penSources[source] || `Touche ${source.slice(4)}`

export class PenButtons {
  constructor(perform) { this.perform = perform; this.actions = loadPenActions(); this.down = new Map(); this.buttons = 0; this.listening = null }

  press(source) {
    if (this.down.has(source)) return
    if (this.listening) { this.down.set(source, { action: 'none' }); this.listening(source); return }
    const action = this.actions[source] || 'none'
    this.down.set(source, { action, used: false })
    if (action !== 'none' && !heldActions.includes(action)) this.perform(action)
  }

  release(source) {
    const press = this.down.get(source)
    this.down.delete(source)
    if (press && !press.used && ['eraser', 'highlighter'].includes(press.action)) this.perform(press.action)
  }

  /** Call for every pen event: buttons are only known through them. */
  sync(event) {
    if (event.pointerType !== 'pen') return
    for (const [bit, source] of [[2, 'primary'], [4, 'secondary']]) {
      if ((event.buttons & bit) && !(this.buttons & bit)) this.press(source)
      else if (!(event.buttons & bit) && (this.buttons & bit)) this.release(source)
    }
    this.buttons = event.buttons
  }

  /** What the pen does as it lands: a tool, 'pan', 'none' for a mere click, or null for the chosen tool. */
  land() {
    let held = null
    for (const press of this.down.values()) {
      press.used = true
      held = heldActions.includes(press.action) ? press.action : held || (press.action === 'none' ? null : 'none')
    }
    return held
  }
}
