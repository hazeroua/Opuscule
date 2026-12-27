import { useSyncExternalStore } from 'react'

/**
 * Sons et vibrations d'Opuscule.
 * Un son marque ce qui se termine, se crée ou disparaît; la navigation ne fait
 * que vibrer, et l'écriture reste muette. Même vocabulaire dans l'APK (Feel.kt),
 * mêmes fichiers (client/scripts/generate-sounds.py).
 */
const CUES = {
  tap: { buzz: 8 },
  error: { buzz: [26, 60, 26] },
  done: { sound: 'done', buzz: [10, 55, 16] },
  retry: { sound: 'retry', buzz: 22 },
  finish: { sound: 'finish', buzz: [12, 90, 12, 90, 12, 90, 34] },
  drop: { sound: 'drop', buzz: 14 },
  remove: { sound: 'remove', buzz: 26 },
  page: { sound: 'page', buzz: 6 },
  bell: { sound: 'bell', buzz: 40 },
  lock: { sound: 'lock', buzz: [10, 70, 24] },
}
// Les réussites qui s'enchaînent montent la gamme pentatonique, puis restent en haut.
const LADDER = [0, 2, 4, 7, 9]
const LADDER_REST = 45_000
const KEY = 'pw-feel'

let settings = { sound: true, haptic: true }
try { settings = { ...settings, ...JSON.parse(localStorage.getItem(KEY) || '{}') } } catch { /* stockage indisponible */ }
const listeners = new Set()

let context = null
let recording = 0
let streak = 0
let lastDone = 0
const buffers = new Map()

export const canVibrate = typeof navigator !== 'undefined' && Boolean(navigator.vibrate) && window.matchMedia('(pointer: coarse)').matches

function load(name) {
  if (!buffers.has(name)) {
    buffers.set(name, fetch(`/sounds/feel_${name}.wav`)
      .then(response => { if (!response.ok) throw new Error(response.status); return response.arrayBuffer() })
      .then(data => context.decodeAudioData(data))
      .catch(() => { buffers.delete(name); return null }))
  }
  return buffers.get(name)
}

// Un navigateur n'autorise le son qu'après un geste : le premier prépare tout.
function wake() {
  if (!settings.sound) return
  try {
    if (!context) {
      // « ambient » : se tait avec l'interrupteur silencieux et ne coupe pas la musique.
      if (navigator.audioSession) navigator.audioSession.type = 'ambient'
      context = new AudioContext({ latencyHint: 'interactive' })
      ;['done', 'drop', 'retry', 'remove'].forEach(load)
    }
    if (context.state === 'suspended') context.resume().catch(() => {})
  } catch { context = null }
}
if (typeof window !== 'undefined') {
  window.addEventListener('pointerdown', wake, { capture: true, passive: true })
  window.addEventListener('keydown', wake, { capture: true, passive: true })
}

async function play(name, rate) {
  if (!context) return
  const asked = performance.now()
  const buffer = await load(name)
  // Un son en retard ne raconte plus rien.
  if (!buffer || performance.now() - asked > 400 || context.state !== 'running') return
  const source = context.createBufferSource()
  const gain = context.createGain()
  source.buffer = buffer
  source.playbackRate.value = rate
  gain.gain.value = 0.55
  source.connect(gain).connect(context.destination)
  source.start()
}

export function feel(name) {
  const cue = CUES[name]
  if (!cue || recording || document.hidden) return
  let rate = 1
  if (name === 'done') {
    const now = Date.now()
    streak = now - lastDone < LADDER_REST ? Math.min(streak + 1, LADDER.length - 1) : 0
    lastDone = now
    rate = 2 ** (LADDER[streak] / 12)
  } else if (name === 'retry' || name === 'finish') lastDone = 0
  if (settings.haptic && canVibrate) navigator.vibrate(cue.buzz)
  if (settings.sound && cue.sound) play(cue.sound, rate)
}

/** Le micro ne doit pas entendre l'application : chaque hush(true) attend son hush(false). */
export function hush(on) { recording = Math.max(0, recording + (on ? 1 : -1)) }

export function setFeel(change) {
  settings = { ...settings, ...change }
  try { localStorage.setItem(KEY, JSON.stringify(settings)) } catch { /* préférence gardée pour la session */ }
  listeners.forEach(listener => listener())
  if (change.sound || change.haptic) { wake(); feel('done') }
}

export function useFeel() {
  return useSyncExternalStore(listener => { listeners.add(listener); return () => listeners.delete(listener) }, () => settings)
}
