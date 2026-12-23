import { useLayoutEffect, useRef } from 'react'

export function useNotebookScroll(ink, desk) {
  const gestures = useRef({ touches: new Map(), center: null, blocked: false })
  useLayoutEffect(() => {
    gestures.current = { touches: new Map(), center: null, blocked: false }
  }, [ink])

  function center(points) {
    const fingers = [...points.values()].slice(0, 2)
    return { x: (fingers[0].x + fingers[1].x) / 2, y: (fingers[0].y + fingers[1].y) / 2 }
  }

  return {
    down(event, cancelInk) {
      if (event.pointerType !== 'touch') return false
      const state = gestures.current
      event.currentTarget.setPointerCapture(event.pointerId)
      state.touches.set(event.pointerId, { x: event.clientX, y: event.clientY })
      if (state.touches.size >= 2) {
        state.blocked = true
        state.center = center(state.touches)
        cancelInk()
      }
      return state.blocked
    },
    move(event) {
      if (event.pointerType !== 'touch') return false
      const state = gestures.current
      if (state.touches.has(event.pointerId)) state.touches.set(event.pointerId, { x: event.clientX, y: event.clientY })
      if (state.touches.size >= 2 && state.center) {
        const next = center(state.touches)
        desk.current?.scrollBy(state.center.x - next.x, state.center.y - next.y)
        state.center = next
      }
      return state.blocked
    },
    up(event) {
      if (event.pointerType !== 'touch') return false
      const state = gestures.current
      const blocked = state.blocked
      state.touches.delete(event.pointerId)
      state.center = state.touches.size >= 2 ? center(state.touches) : null
      if (!state.touches.size) state.blocked = false
      return blocked
    },
  }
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
