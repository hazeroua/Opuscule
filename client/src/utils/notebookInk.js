import { useLayoutEffect, useRef } from 'react'

// `penPans` lets a pen move the sheet like a finger. The palm resting beside it is then ignored.
export function useNotebookScroll(ink, transform, penPans = () => false) {
  const gestures = useRef({ touches: new Map(), lastPair: null, blocked: false, frame: 0 })
  const apply = useRef(transform)
  apply.current = transform
  useLayoutEffect(() => {
    return () => {
      cancelAnimationFrame(gestures.current.frame)
      gestures.current = { touches: new Map(), lastPair: null, blocked: false, frame: 0 }
    }
  }, [ink])

  function pair(points) {
    const [a, b] = points.values()
    return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, span: Math.hypot(a.x - b.x, a.y - b.y) }
  }

  function flush() {
    const state = gestures.current
    state.frame = 0
    if (state.touches.size < 2 || !state.lastPair) return
    const next = pair(state.touches)
    const previous = state.lastPair
    state.lastPair = next
    const ratio = previous.span > 12 && next.span > 12 ? next.span / previous.span : 1
    apply.current({ x: previous.x - next.x, y: previous.y - next.y, ratio, clientX: previous.x, clientY: previous.y })
  }

  return {
    down(event, cancelInk, capture = true, allowSinglePan = false) {
      const state = gestures.current
      const pen = event.pointerType === 'pen' && penPans()
      if (event.pointerType !== 'touch' && !pen) return false
      if (pen) state.touches.clear()
      else if ([...state.touches.values()].some(point => point.pen)) return true
      if (capture) event.currentTarget.setPointerCapture(event.pointerId)
      state.touches.set(event.pointerId, { x: event.clientX, y: event.clientY, allowSinglePan, pen })
      if (state.touches.size >= 2) {
        state.blocked = true
        state.lastPair = pair(state.touches)
        cancelInk()
      }
      return state.blocked
    },
    move(event) {
      const state = gestures.current
      if (event.pointerType !== 'touch' && !state.touches.has(event.pointerId)) return false
      const previous = state.touches.get(event.pointerId)
      // Until it really moves, a contact keeps its starting point: a slow drag counts too.
      const waiting = state.touches.size === 1 && previous?.allowSinglePan && !state.blocked &&
        Math.hypot(previous.x - event.clientX, previous.y - event.clientY) < (previous.pen ? 6 : 3)
      if (previous && !waiting) state.touches.set(event.pointerId, { ...previous, x: event.clientX, y: event.clientY })
      if (state.touches.size >= 2 && !state.frame) state.frame = requestAnimationFrame(flush)
      if (state.touches.size === 1 && previous?.allowSinglePan && !state.lastPair) {
        const x = previous.x - event.clientX, y = previous.y - event.clientY
        if (!waiting) {
          state.blocked = true
          event.currentTarget.setPointerCapture(event.pointerId)
          apply.current({ x, y, ratio: 1 })
        }
      }
      return state.blocked
    },
    up(event) {
      const state = gestures.current
      if (event.pointerType !== 'touch' && !state.touches.has(event.pointerId)) return false
      const blocked = state.blocked
      if (state.frame) {
        cancelAnimationFrame(state.frame)
        flush()
      }
      state.touches.delete(event.pointerId)
      state.lastPair = state.touches.size >= 2 ? pair(state.touches) : null
      if (!state.touches.size) state.blocked = false
      return blocked
    },
  }
}

export const isShapeTool = tool => tool === 'line' || tool === 'circle' || tool === 'rectangle'
export const defaultInkOpacity = tool => ({ highlighter: .33, pencil: .62, eraser: .24 })[tool] ?? 1

export function shapeSamples(tool, points) {
  if (!isShapeTool(tool) || points.length < 2) return points
  const a = points[0], b = points.at(-1)
  if (tool === 'line') return [a, b]
  if (tool === 'rectangle') return [a, { x: b.x, y: a.y }, b, { x: a.x, y: b.y }, a]
  const radius = Math.hypot(b.x - a.x, b.y - a.y)
  return Array.from({ length: 65 }, (_, i) => {
    const angle = i * Math.PI / 32
    return { x: a.x + Math.cos(angle) * radius, y: a.y + Math.sin(angle) * radius }
  })
}

export function smoothInkPoints(points) {
  if (points.length < 3) return points
  return points.map((point, index) => {
    if (index === 0 || index === points.length - 1) return point
    const a = points[index - 1], b = points[index + 1]
    return {
      x: (a.x + 2 * point.x + b.x) / 4,
      y: (a.y + 2 * point.y + b.y) / 4,
      p: ((a.p ?? .5) + 2 * (point.p ?? .5) + (b.p ?? .5)) / 4,
    }
  })
}

function smoothSide(points, isFirst = true) {
  if (!points.length) return ''
  let path = `${isFirst ? 'M' : 'L'}${points[0].x},${points[0].y}`
  for (let i = 1; i < points.length - 1; i += 1) {
    const point = points[i], next = points[i + 1]
    path += ` Q${point.x},${point.y} ${(point.x + next.x) / 2},${(point.y + next.y) / 2}`
  }
  if (points.length > 1) path += ` L${points.at(-1).x},${points.at(-1).y}`
  return path
}

export function pressureOutline(points, width) {
  const radii = points.map(point => width * (.45 + (point.p ?? .5) * 1.1) / 2)
  const normals = points.map((_, i) => {
    const a = points[Math.max(0, i - 1)], b = points[Math.min(i + 1, points.length - 1)]
    const length = Math.hypot(b.x - a.x, b.y - a.y) || 1
    return { x: (a.y - b.y) / length, y: (b.x - a.x) / length }
  })
  const edge = side => points.map((point, i) => ({
    x: point.x + side * normals[i].x * radii[i],
    y: point.y + side * normals[i].y * radii[i],
  }))
  return { path: smoothSide(edge(1)) + smoothSide(edge(-1).reverse(), false) + ' Z', radii }
}

export const smoothCenterline = points => smoothSide(points)
