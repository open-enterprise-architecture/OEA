import { snap } from './grid'

// The course of a line (US-122, design D2 to D4 of us-122-connection-routing): pure functions in pt, without the canvas library.
// A route is the drawn line of an edge: a polyline for the straight and the right-angled course, cubic curves for the curved one,
// with the information the canvas needs (where a new bend point goes, where the name is drawn, the direction of the arrowhead).
// The bend points stay the stored ones; the corners between them are computed and never stored. Crossings are found for all lines
// together and drawn as small arcs of the upper line.

export type Routing = 'straight' | 'curved' | 'orthogonal'

/** A point in pt. */
export interface Point {
  x: number
  y: number
}

/** The part of a shape that the lines need. */
export interface Box {
  x: number
  y: number
  width: number
  height: number
}

/** A cubic Bézier curve: start, two control points, end. */
export type Cubic = [Point, Point, Point, Point]

/** The drawn line of an edge. */
export interface Route {
  routing: Routing
  /** the polyline of the line; a curve is flattened within 0.5 pt */
  line: Point[]
  /** for each segment of `line` the index at which a bend point set on it is inserted into the bend points of the edge */
  slots: number[]
  /** the cubic pieces of a curved line, one per piece between two neighbouring points */
  curves?: Cubic[]
  /** the direction in which the line arrives at its end, for the arrowhead */
  endDirection: Point
}

/** The distance in pt that a computed line keeps from a grid-less gap or side at the loop around overlapping shapes. */
const LOOP_MARGIN = 15
const FLATNESS = 0.5

const same = (a: Point, b: Point): boolean => Math.abs(a.x - b.x) < 1e-9 && Math.abs(a.y - b.y) < 1e-9

function mid(lo: number, hi: number): number {
  return (lo + hi) / 2
}

/** The grid line nearest to the centre of `lo` to `hi` that lies within it; the centre when none does. */
export function gridWithin(lo: number, hi: number): number {
  const centre = mid(lo, hi)
  let line = snap(centre)
  if (line < lo) line = Math.ceil(lo / 5) * 5
  if (line > hi) line = Math.floor(hi / 5) * 5
  return line >= lo && line <= hi ? line : centre
}

function overlap(aLo: number, aHi: number, bLo: number, bHi: number): [number, number] | undefined {
  const lo = Math.max(aLo, bLo)
  const hi = Math.min(aHi, bHi)
  return hi > lo ? [lo, hi] : undefined
}

const right = (box: Box): number => box.x + box.width
const bottom = (box: Box): number => box.y + box.height
const centre = (box: Box): Point => ({ x: box.x + box.width / 2, y: box.y + box.height / 2 })

/** The point where the line from the centre of the shape towards `toward` leaves the shape. */
export function borderPoint(box: Box, toward: Point): Point {
  const c = centre(box)
  const dx = toward.x - c.x
  const dy = toward.y - c.y
  if (dx === 0 && dy === 0) {
    return c
  }
  const scale = Math.min(dx === 0 ? Infinity : box.width / 2 / Math.abs(dx), dy === 0 ? Infinity : box.height / 2 / Math.abs(dy), 1)
  return { x: c.x + dx * scale, y: c.y + dy * scale }
}

// ---- the building of a polyline ----

class Builder {
  readonly line: Point[] = []
  readonly slots: number[] = []

  start(point: Point): this {
    this.line.push(point)
    return this
  }

  /** A segment from the last point to `point` in the interval `slot`; a segment of no length is left out. */
  to(point: Point, slot: number): this {
    const last = this.line.at(-1)!
    if (!same(last, point)) {
      this.line.push(point)
      this.slots.push(slot)
    }
    return this
  }

  /** The direction (-1, 0 or 1 per axis) of the last segment. */
  get direction(): Point {
    const a = this.line.at(-2)
    const b = this.line.at(-1)
    return a && b ? { x: Math.sign(b.x - a.x), y: Math.sign(b.y - a.y) } : { x: 1, y: 0 }
  }
}

/** How two boxes face each other: along x (`h`), along y (`v`), or not at all because they overlap on both axes (`both`). */
function facing(source: Box, target: Box): 'h' | 'v' | 'both' {
  const ox = overlap(source.x, right(source), target.x, right(target))
  const oy = overlap(source.y, bottom(source), target.y, bottom(target))
  if (ox && oy) return 'both'
  if (oy) return 'h'
  if (ox) return 'v'
  const gapX = Math.max(target.x - right(source), source.x - right(target))
  const gapY = Math.max(target.y - bottom(source), source.y - bottom(target))
  return gapX >= gapY ? 'h' : 'v'
}

/** The corners of the line around two shapes that overlap: out of the right side of the source, round both, into the top of the target. */
function aroundBoth(source: Box, target: Box): Point[] {
  const top = Math.min(source.y, target.y)
  const outer = Math.max(right(source), right(target)) + LOOP_MARGIN
  const above = top - LOOP_MARGIN
  const ys = gridWithin(source.y, bottom(source))
  const xt = gridWithin(target.x, right(target))
  return [
    { x: right(source), y: ys },
    { x: outer, y: ys },
    { x: outer, y: above },
    { x: xt, y: above },
    { x: xt, y: target.y },
  ]
}

/** The right-angled line of two shapes without bend points (design D2). */
function orthogonalBetween(source: Box, target: Box): Point[] {
  const kind = facing(source, target)
  if (kind === 'both') {
    return aroundBoth(source, target)
  }
  if (kind === 'h') {
    const toRight = right(source) <= target.x
    const sx = toRight ? right(source) : source.x
    const tx = toRight ? target.x : right(target)
    const oy = overlap(source.y, bottom(source), target.y, bottom(target))
    if (oy) {
      const y = gridWithin(oy[0], oy[1])
      return [{ x: sx, y }, { x: tx, y }]
    }
    const ys = gridWithin(source.y, bottom(source))
    const yt = gridWithin(target.y, bottom(target))
    const xm = gridWithin(Math.min(sx, tx), Math.max(sx, tx))
    return [{ x: sx, y: ys }, { x: xm, y: ys }, { x: xm, y: yt }, { x: tx, y: yt }]
  }
  const below = bottom(source) <= target.y
  const sy = below ? bottom(source) : source.y
  const ty = below ? target.y : bottom(target)
  const ox = overlap(source.x, right(source), target.x, right(target))
  if (ox) {
    const x = gridWithin(ox[0], ox[1])
    return [{ x, y: sy }, { x, y: ty }]
  }
  const xs = gridWithin(source.x, right(source))
  const xt = gridWithin(target.x, right(target))
  const ym = gridWithin(Math.min(sy, ty), Math.max(sy, ty))
  return [{ x: xs, y: sy }, { x: xs, y: ym }, { x: xt, y: ym }, { x: xt, y: ty }]
}

/**
 * The way from a shape to a point at a right angle to one of its sides, with as few corners as possible (design D2): the point on the
 * side, a corner if the point lies outside the ranges of both axes of the shape, and the point. A point inside the shape is reached from
 * the side nearest to it. `arrived` is the direction in which the line reached the point: with a corner to choose, the line does not turn
 * back onto itself.
 */
function attach(box: Box, p: Point, arrived?: Point): Point[] {
  const inX = p.x >= box.x && p.x <= right(box)
  const inY = p.y >= box.y && p.y <= bottom(box)
  if (inX && inY) {
    const sides: [number, Point][] = [
      [right(box) - p.x, { x: right(box), y: p.y }],
      [bottom(box) - p.y, { x: p.x, y: bottom(box) }],
      [p.x - box.x, { x: box.x, y: p.y }],
      [p.y - box.y, { x: p.x, y: box.y }],
    ]
    return [sides.reduce((best, side) => (side[0] < best[0] ? side : best))[1], p]
  }
  if (inX) {
    return [{ x: p.x, y: p.y < box.y ? box.y : bottom(box) }, p]
  }
  if (inY) {
    return [{ x: p.x < box.x ? box.x : right(box), y: p.y }, p]
  }
  const dx = p.x < box.x ? box.x - p.x : p.x - right(box)
  const dy = p.y < box.y ? box.y - p.y : p.y - bottom(box)
  const backX = arrived !== undefined && arrived.x !== 0 && Math.sign(centre(box).x - p.x) === -arrived.x
  const backY = arrived !== undefined && arrived.y !== 0 && Math.sign(centre(box).y - p.y) === -arrived.y
  // the first way reaches the point along y, the second one along x
  if (backX || (!backY && dx >= dy)) {
    const ys = gridWithin(box.y, bottom(box))
    return [{ x: p.x < box.x ? box.x : right(box), y: ys }, { x: p.x, y: ys }, p]
  }
  const xs = gridWithin(box.x, right(box))
  return [{ x: xs, y: p.y < box.y ? box.y : bottom(box) }, { x: xs, y: p.y }, p]
}

/** The loop of a connection of a shape to itself: three computed points that the line runs through (right-angled already). */
export function selfLoop(box: Box): Point[] {
  const c = centre(box)
  return [
    { x: c.x + box.width / 2 + 30, y: c.y },
    { x: c.x + box.width / 2 + 30, y: c.y - box.height / 2 - 30 },
    { x: c.x, y: c.y - box.height / 2 - 30 },
  ]
}

/** The right-angled line through the bend points (design D2). */
function orthogonalLine(source: Box, target: Box, bends: Point[], selfEdge: boolean): { line: Point[]; slots: number[] } {
  const builder = new Builder()
  if (bends.length === 0) {
    const way = selfEdge ? [borderPoint(source, selfLoop(source)[0]!), ...selfLoop(source), borderPoint(target, selfLoop(target).at(-1)!)] : orthogonalBetween(source, target)
    builder.start(way[0]!)
    // the three points of a loop are stored with the first bend point set on it, so its segments name their places among them
    way.slice(1).forEach((point, i) => builder.to(point, selfEdge ? i : 0))
    return { line: builder.line, slots: builder.slots }
  }
  const first = attach(source, bends[0]!)
  builder.start(first[0]!)
  first.slice(1).forEach((point) => builder.to(point, 0))
  for (let i = 1; i < bends.length; i += 1) {
    const from = builder.line.at(-1)!
    const to = bends[i]!
    if (from.x !== to.x && from.y !== to.y) {
      const arrived = builder.direction
      const horizontal = arrived.x !== 0
      // continue along the axis the line arrives on, unless that turns back onto itself
      const turnsBack = horizontal ? Math.sign(to.x - from.x) === -arrived.x : Math.sign(to.y - from.y) === -arrived.y
      const alongX = horizontal !== turnsBack
      builder.to(alongX ? { x: to.x, y: from.y } : { x: from.x, y: to.y }, i)
    }
    builder.to(to, i)
  }
  const last = attach(target, bends.at(-1)!, builder.line.length > 1 ? builder.direction : undefined).reverse()
  last.slice(1).forEach((point) => builder.to(point, bends.length))
  return { line: builder.line, slots: builder.slots }
}

// ---- curves ----

/**
 * The cubic pieces of a centripetal Catmull-Rom curve through the points (no loops between points that lie close together), and for each
 * piece its place among all the points: equal neighbours count once, but keep their places.
 */
function catmullRom(points: Point[]): { curves: Cubic[]; slots: number[] } {
  const kept = points.map((_, i) => i).filter((i) => i === 0 || !same(points[i]!, points[i - 1]!))
  const distinct = kept.map((i) => points[i]!)
  const slots = kept.slice(1).map((i) => i - 1)
  const curves: Cubic[] = []
  for (let i = 0; i + 1 < distinct.length; i += 1) {
    const p0 = distinct[i - 1] ?? distinct[i]!
    const p1 = distinct[i]!
    const p2 = distinct[i + 1]!
    const p3 = distinct[i + 2] ?? p2
    const d1 = Math.hypot(p1.x - p0.x, p1.y - p0.y) ** 0.5
    const d2 = Math.hypot(p2.x - p1.x, p2.y - p1.y) ** 0.5
    const d3 = Math.hypot(p3.x - p2.x, p3.y - p2.y) ** 0.5
    const control = (a: Point, b: Point, c: Point, da: number, db: number): Point => {
      // the control point next to `b`, between `a` and `c`; a missing neighbour (distance 0) leaves the third of the way to the other end
      if (da < 1e-9) {
        return { x: b.x + (c.x - b.x) / 3, y: b.y + (c.y - b.y) / 3 }
      }
      const k = 3 * da * (da + db)
      return {
        x: (da * da * c.x - db * db * a.x + (2 * da * da + 3 * da * db + db * db) * b.x) / k,
        y: (da * da * c.y - db * db * a.y + (2 * da * da + 3 * da * db + db * db) * b.y) / k,
      }
    }
    curves.push([p1, control(p0, p1, p2, d1, d2), control(p3, p2, p1, d3, d2), p2])
  }
  return { curves, slots }
}

/** The cubic piece from the leave point of one side to the leave point of the other, at a right angle to both sides (design D3). */
function curveBetween(source: Box, target: Box): Cubic[] | undefined {
  const kind = facing(source, target)
  if (kind === 'both') {
    return undefined
  }
  if (kind === 'h') {
    const toRight = right(source) <= target.x
    const start = { x: toRight ? right(source) : source.x, y: gridWithin(source.y, bottom(source)) }
    const end = { x: toRight ? target.x : right(target), y: gridWithin(target.y, bottom(target)) }
    const half = (end.x - start.x) / 2
    return [[start, { x: start.x + half, y: start.y }, { x: end.x - half, y: end.y }, end]]
  }
  const below = bottom(source) <= target.y
  const start = { x: gridWithin(source.x, right(source)), y: below ? bottom(source) : source.y }
  const end = { x: gridWithin(target.x, right(target)), y: below ? target.y : bottom(target) }
  const half = (end.y - start.y) / 2
  return [[start, { x: start.x, y: start.y + half }, { x: end.x, y: end.y - half }, end]]
}

function cubicAt(c: Cubic, t: number): Point {
  const u = 1 - t
  return {
    x: u * u * u * c[0].x + 3 * u * u * t * c[1].x + 3 * u * t * t * c[2].x + t * t * t * c[3].x,
    y: u * u * u * c[0].y + 3 * u * u * t * c[1].y + 3 * u * t * t * c[2].y + t * t * t * c[3].y,
  }
}

function split(c: Cubic): [Cubic, Cubic] {
  const lerp = (a: Point, b: Point): Point => ({ x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 })
  const ab = lerp(c[0], c[1])
  const bc = lerp(c[1], c[2])
  const cd = lerp(c[2], c[3])
  const abc = lerp(ab, bc)
  const bcd = lerp(bc, cd)
  const m = lerp(abc, bcd)
  return [[c[0], ab, abc, m], [m, bcd, cd, c[3]]]
}

function distanceToChord(p: Point, a: Point, b: Point): number {
  const dx = b.x - a.x
  const dy = b.y - a.y
  const length = Math.hypot(dx, dy)
  return length === 0 ? Math.hypot(p.x - a.x, p.y - a.y) : Math.abs((p.x - a.x) * dy - (p.y - a.y) * dx) / length
}

/** The polyline points after the start of a curve, within `FLATNESS` pt of it. */
function flatten(c: Cubic, out: Point[], depth = 0): void {
  // the curve lies within 3/4 of the larger distance of its control points from the chord
  if (depth >= 12 || 0.75 * Math.max(distanceToChord(c[1], c[0], c[3]), distanceToChord(c[2], c[0], c[3])) <= FLATNESS) {
    out.push(c[3])
    return
  }
  const [left, rightHalf] = split(c)
  flatten(left, out, depth + 1)
  flatten(rightHalf, out, depth + 1)
}

function curvedRoute(curves: Cubic[], places: number[]): Route {
  const line: Point[] = [curves[0]![0]]
  const slots: number[] = []
  curves.forEach((curve, index) => {
    const before = line.length
    flatten(curve, line)
    for (let i = before; i < line.length; i += 1) slots.push(places[index]!)
  })
  const last = curves.at(-1)!
  const tail = !same(last[3], last[2]) ? last[2] : last[1]
  const end = last[3]
  const length = Math.hypot(end.x - tail.x, end.y - tail.y) || 1
  return { routing: 'curved', line, slots, curves, endDirection: { x: (end.x - tail.x) / length, y: (end.y - tail.y) / length } }
}

function directionOf(line: Point[]): Point {
  const end = line.at(-1)!
  const before = line.at(-2) ?? end
  const length = Math.hypot(end.x - before.x, end.y - before.y) || 1
  return { x: (end.x - before.x) / length, y: (end.y - before.y) / length }
}

/** A route that is a polyline: the straight or right-angled line, or a hierarchy line. */
export function polylineRoute(routing: Routing, line: Point[], slots?: number[]): Route {
  return { routing, line, slots: slots ?? line.slice(1).map(() => 0), endDirection: directionOf(line) }
}

/** The straight line of a hierarchy line or of a test: one segment after the other, all in the interval 0. */
export function straightRoute(line: Point[]): Route {
  return polylineRoute('straight', line, line.slice(1).map((_, i) => i))
}

/** What the route of an edge needs: its shapes' boxes, its course and its bend points. */
export interface RouteInput {
  routing: Routing
  source: Box
  target: Box
  /** the shapes are the same shape */
  selfEdge: boolean
  bends: Point[]
}

/** The drawn line of an edge in its course (design D2, D3); a straight line leaves the shapes where the line towards the next point does. */
export function routeOf(input: RouteInput): Route {
  const { source, target, bends, selfEdge } = input
  const ownBends = bends.length === 0 && selfEdge ? selfLoop(source) : bends
  if (input.routing === 'orthogonal') {
    const { line, slots } = orthogonalLine(source, target, bends, selfEdge)
    return polylineRoute('orthogonal', line, slots)
  }
  if (input.routing === 'curved') {
    const alone = bends.length === 0 && !selfEdge
    const between = alone ? curveBetween(source, target) : undefined
    if (between) {
      return curvedRoute(between, [0])
    }
    const through = alone ? orthogonalBetween(source, target) : [borderPoint(source, ownBends[0] ?? centre(target)), ...ownBends, borderPoint(target, ownBends.at(-1) ?? centre(source))]
    const { curves, slots } = catmullRom(through)
    if (curves.length > 0) {
      // the corners around overlapping shapes are not stored, so every piece is the same place
      return curvedRoute(curves, alone ? slots.map(() => 0) : slots)
    }
  }
  const start = borderPoint(source, ownBends[0] ?? centre(target))
  const end = borderPoint(target, ownBends.at(-1) ?? centre(source))
  const line = [start, ...ownBends, end]
  return polylineRoute('straight', line, line.slice(1).map((_, i) => i))
}

// ---- reading a route ----

/** The index at which a bend point set at `point` is inserted: the interval of the drawn piece that `point` is nearest to. */
export function slotAt(route: Route, point: Point): number {
  let best = 0
  let distance = Infinity
  for (let i = 0; i + 1 < route.line.length; i += 1) {
    const d = distanceToSegment(point, route.line[i]!, route.line[i + 1]!)
    if (d < distance) {
      distance = d
      best = route.slots[i] ?? i
    }
  }
  return best
}

export function distanceToSegment(p: Point, a: Point, b: Point): number {
  const dx = b.x - a.x
  const dy = b.y - a.y
  const lengthSquared = dx * dx + dy * dy
  const t = lengthSquared === 0 ? 0 : Math.max(0, Math.min(1, ((p.x - a.x) * dx + (p.y - a.y) * dy) / lengthSquared))
  return Math.hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
}

/**
 * Where the name of the connection is drawn and a bend point is added from the keyboard: the middle of the longest straight segment,
 * for a curve the middle of its longest piece between two neighbouring points (design D5).
 */
export function labelPointOf(route: Route): Point {
  const line = route.line
  if (route.routing === 'curved') {
    const lengths = new Map<number, number>()
    for (let i = 0; i + 1 < line.length; i += 1) {
      lengths.set(route.slots[i]!, (lengths.get(route.slots[i]!) ?? 0) + Math.hypot(line[i + 1]!.x - line[i]!.x, line[i + 1]!.y - line[i]!.y))
    }
    let slot = 0
    let best = -1
    for (const [key, length] of lengths) {
      if (length > best) {
        best = length
        slot = key
      }
    }
    let walked = 0
    for (let i = 0; i + 1 < line.length; i += 1) {
      if (route.slots[i] !== slot) continue
      const length = Math.hypot(line[i + 1]!.x - line[i]!.x, line[i + 1]!.y - line[i]!.y)
      if (walked + length >= best / 2) {
        const t = length === 0 ? 0 : (best / 2 - walked) / length
        return { x: line[i]!.x + (line[i + 1]!.x - line[i]!.x) * t, y: line[i]!.y + (line[i + 1]!.y - line[i]!.y) * t }
      }
      walked += length
    }
  }
  let best = 0
  let point = line[0]!
  for (let i = 0; i + 1 < line.length; i += 1) {
    const length = Math.hypot(line[i + 1]!.x - line[i]!.x, line[i + 1]!.y - line[i]!.y)
    if (length >= best) {
      best = length
      point = { x: (line[i]!.x + line[i + 1]!.x) / 2, y: (line[i]!.y + line[i + 1]!.y) / 2 }
    }
  }
  return point
}

/** The box around the drawn line. */
export function routeBounds(route: Route): Box {
  const xs = route.line.map((point) => point.x)
  const ys = route.line.map((point) => point.y)
  const x = Math.min(...xs)
  const y = Math.min(...ys)
  return { x, y, width: Math.max(...xs) - x, height: Math.max(...ys) - y }
}

// ---- the crossings (design D4) ----

/** The radius of the arc that the upper line makes over the lower one, in pt. */
export const ARC_RADIUS = 4
/** The distance an arc keeps from a corner, a bend point or an end of its line, in pt. */
export const ARC_MARGIN = 6
const EPS = 1e-9

/** An arc on a segment of a line: its middle at distance `at` from the start of the segment, half its width `half`. */
export interface Arc {
  segment: number
  at: number
  half: number
}

/** One line for the search of the crossings. */
export interface CrossingLine {
  id: string
  route: Route
}

interface Segment {
  line: number
  index: number
  ax: number
  ay: number
  dx: number
  dy: number
  length: number
  /** the distances from the start at which the segment makes an arc */
  ats: number[]
}

const CELL = 128

/**
 * The arcs of all lines (hierarchy lines are not passed). The upper line is the one with the greater ID; if it is curved and the lower one
 * is not, the lower one makes the arc, and two curved lines cross without one. No arc lies within 6 pt of a corner, a bend point or an end
 * of the line that makes it, nor where lines only touch or run side by side; arcs closer than 8 pt become one wider arc.
 */
export function crossings(lines: CrossingLine[]): Map<string, Arc[]> {
  const segments: Segment[] = []
  const cells = new Map<number, number[]>()
  const key = (cx: number, cy: number): number => cx * 1_000_003 + cy
  // the place of each line in the order of the IDs: compared once here, not at every crossing
  const rank: number[] = []
  lines
    .map((_, line) => line)
    .sort((a, b) => (lines[a]!.id < lines[b]!.id ? -1 : 1))
    .forEach((line, place) => (rank[line] = place))
  const curved = lines.map((entry) => entry.route.routing === 'curved')
  lines.forEach((entry, line) => {
    const points = entry.route.line
    for (let i = 0; i + 1 < points.length; i += 1) {
      const a = points[i]!
      const b = points[i + 1]!
      const id = segments.length
      segments.push({ line, index: i, ax: a.x, ay: a.y, dx: b.x - a.x, dy: b.y - a.y, length: Math.hypot(b.x - a.x, b.y - a.y), ats: [] })
      walk(a, b, (cx, cy) => {
        const k = key(cx, cy)
        const list = cells.get(k)
        if (list) list.push(id)
        else cells.set(k, [id])
      })
    }
  })
  for (const [cell, list] of cells) {
    for (let i = 0; i < list.length; i += 1) {
      const a = segments[list[i]!]!
      for (let j = i + 1; j < list.length; j += 1) {
        const b = segments[list[j]!]!
        if (a.line === b.line || (curved[a.line] && curved[b.line])) continue
        // the crossing inside both segments; none where they touch at an end, are parallel or run on top of each other
        const denominator = a.dx * b.dy - a.dy * b.dx
        if (Math.abs(denominator) < EPS) continue
        const qx = b.ax - a.ax
        const qy = b.ay - a.ay
        const t = (qx * b.dy - qy * b.dx) / denominator
        if (t <= EPS || t >= 1 - EPS) continue
        const u = (qx * a.dy - qy * a.dx) / denominator
        if (u <= EPS || u >= 1 - EPS) continue
        // two segments may share several cells: the crossing counts in the cell it lies in
        if (key(Math.floor((a.ax + t * a.dx) / CELL), Math.floor((a.ay + t * a.dy) / CELL)) !== cell) continue
        const upperIsA = rank[a.line]! > rank[b.line]!
        const makerIsA = curved[(upperIsA ? a : b).line] ? !upperIsA : upperIsA
        const maker = makerIsA ? a : b
        const at = (makerIsA ? t : u) * maker.length
        if (at < ARC_MARGIN - EPS || maker.length - at < ARC_MARGIN - EPS) continue
        maker.ats.push(at)
      }
    }
  }
  const result = new Map<string, Arc[]>()
  for (const { line, index, ats } of segments) {
    if (ats.length === 0) continue
    const id = lines[line]!.id
    let arcs = result.get(id)
    if (!arcs) result.set(id, (arcs = []))
    ats.sort((x, y) => x - y)
    let from = ats[0]!
    let to = from
    for (const at of ats) {
      if (at - to >= 2 * ARC_RADIUS - EPS) {
        arcs.push({ segment: index, at: (from + to) / 2, half: (to - from) / 2 + ARC_RADIUS })
        from = at
      }
      to = at
    }
    arcs.push({ segment: index, at: (from + to) / 2, half: (to - from) / 2 + ARC_RADIUS })
  }
  return result
}

/** Calls `visit` with each cell of the grid of buckets that the segment passes through. */
function walk(a: Point, b: Point, visit: (cx: number, cy: number) => void): void {
  let cx = Math.floor(a.x / CELL)
  let cy = Math.floor(a.y / CELL)
  const ex = Math.floor(b.x / CELL)
  const ey = Math.floor(b.y / CELL)
  visit(cx, cy)
  if (cx === ex && cy === ey) return
  const dx = b.x - a.x
  const dy = b.y - a.y
  const stepX = Math.sign(dx)
  const stepY = Math.sign(dy)
  let tMaxX = dx === 0 ? Infinity : ((stepX > 0 ? (cx + 1) * CELL : cx * CELL) - a.x) / dx
  let tMaxY = dy === 0 ? Infinity : ((stepY > 0 ? (cy + 1) * CELL : cy * CELL) - a.y) / dy
  const tDeltaX = dx === 0 ? Infinity : (stepX * CELL) / dx
  const tDeltaY = dy === 0 ? Infinity : (stepY * CELL) / dy
  for (let guard = 0; guard < 100_000 && (cx !== ex || cy !== ey); guard += 1) {
    if (tMaxX < tMaxY) {
      cx += stepX
      tMaxX += tDeltaX
    } else {
      cy += stepY
      tMaxY += tDeltaY
    }
    visit(cx, cy)
  }
}

// ---- the path ----

/** The SVG path of a route scaled by `scale` (pt to px), with the arcs of its crossings; a curve has none. */
export function pathOf(route: Route, arcs: Arc[] = [], scale = 1): string {
  const s = (point: Point): string => `${point.x * scale},${point.y * scale}`
  if (route.routing === 'curved' && route.curves) {
    return route.curves.map((c, i) => `${i === 0 ? `M${s(c[0])} ` : ''}C${s(c[1])} ${s(c[2])} ${s(c[3])}`).join(' ')
  }
  const line = route.line
  const parts = [`M${s(line[0]!)}`]
  for (let i = 0; i + 1 < line.length; i += 1) {
    const a = line[i]!
    const b = line[i + 1]!
    const length = Math.hypot(b.x - a.x, b.y - a.y)
    const ux = length === 0 ? 0 : (b.x - a.x) / length
    const uy = length === 0 ? 0 : (b.y - a.y) / length
    // the arc bulges up for a flat segment and to the right for a steep one, whichever way the line runs
    const n = Math.abs(ux) >= Math.abs(uy) ? { x: 0, y: -1 } : { x: 1, y: 0 }
    const sweep = ux * n.y - uy * n.x < 0 ? 1 : 0
    for (const arc of arcs.filter((entry) => entry.segment === i)) {
      parts.push(`L${s({ x: a.x + ux * (arc.at - arc.half), y: a.y + uy * (arc.at - arc.half) })}`)
      parts.push(`A${arc.half * scale},${arc.half * scale} 0 0 ${sweep} ${s({ x: a.x + ux * (arc.at + arc.half), y: a.y + uy * (arc.at + arc.half) })}`)
    }
    parts.push(`L${s(b)}`)
  }
  return parts.join(' ')
}

/** A point of a cubic curve; exported for the tests of the tangents. */
export function curvePoint(curve: Cubic, t: number): Point {
  return cubicAt(curve, t)
}

/** The line of an edge moved onto the grid: the bend points of an edge that becomes right-angled, snapped, neighbours that fall together once. */
export function snapBends(points: Point[]): Point[] {
  const snapped = points.map((point) => ({ x: snap(point.x), y: snap(point.y) }))
  return snapped.filter((point, i) => i === 0 || !same(point, snapped[i - 1]!))
}
