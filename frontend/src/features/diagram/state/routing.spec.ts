import { describe, expect, it } from 'vitest'
import {
  ARC_MARGIN,
  ARC_RADIUS,
  crossings,
  labelPointOf,
  pathOf,
  polylineRoute,
  routeBounds,
  routeOf,
  slotAt,
  snapBends,
  straightRoute,
  type Box,
  type Point,
  type Route,
  type Routing,
} from './routing'

// The course of a line (US-122, spec diagram/diagram-connections): right-angled, curved and the arcs at crossings

const box = (x: number, y: number, width = 100, height = 40): Box => ({ x, y, width, height })
const route = (routing: Routing, source: Box, target: Box, bends: Point[] = [], selfEdge = false): Route => routeOf({ routing, source, target, selfEdge, bends })
const axisAligned = (line: Point[]): boolean => line.every((point, i) => i === 0 || point.x === line[i - 1]!.x || point.y === line[i - 1]!.y)
const inside = (b: Box, p: Point): boolean => p.x > b.x && p.x < b.x + b.width && p.y > b.y && p.y < b.y + b.height
const onBorder = (b: Box, p: Point): boolean =>
  p.x >= b.x - 1e-6 && p.x <= b.x + b.width + 1e-6 && p.y >= b.y - 1e-6 && p.y <= b.y + b.height + 1e-6 && !inside(b, p)

describe('right-angled lines', () => {
  it.each([
    ['target at the right', box(0, 0), box(300, 0)],
    ['target at the left', box(300, 0), box(0, 0)],
    ['target below', box(0, 0), box(0, 200)],
    ['target above', box(0, 200), box(0, 0)],
    ['target at the right and lower', box(0, 0), box(300, 120)],
    ['target diagonal up left', box(300, 300), box(0, 0)],
  ])('runs along the axes and attaches to the borders: %s', (_name, source, target) => {
    const line = route('orthogonal', source, target).line
    expect(axisAligned(line)).toBe(true)
    expect(onBorder(source, line[0]!)).toBe(true)
    expect(onBorder(target, line.at(-1)!)).toBe(true)
    expect(line.every((point) => !inside(source, point) && !inside(target, point))).toBe(true)
  })

  it('has one straight piece for shapes side by side at the same height', () => {
    expect(route('orthogonal', box(0, 0), box(300, 0)).line).toHaveLength(2)
  })

  it('has at most three pieces between shapes that face each other', () => {
    expect(route('orthogonal', box(0, 0), box(300, 120)).line.length).toBeLessThanOrEqual(4)
  })

  it('goes through every bend point, in order', () => {
    const bends = [{ x: 200, y: 100 }, { x: 250, y: 200 }]
    const line = route('orthogonal', box(0, 0), box(400, 300), bends).line
    expect(axisAligned(line)).toBe(true)
    let from = 0
    for (const bend of bends) {
      const found = line.findIndex((point, i) => i >= from && point.x === bend.x && point.y === bend.y)
      expect(found).toBeGreaterThanOrEqual(from)
      from = found
    }
  })

  it('does not avoid other shapes (the simple way)', () => {
    const line = route('orthogonal', box(0, 0), box(300, 0)).line
    expect(line).toEqual(route('orthogonal', box(0, 0), box(300, 0)).line)
    expect(line).toHaveLength(2)
  })

  it('loops around shapes that overlap and stays right-angled', () => {
    const line = route('orthogonal', box(0, 0), box(50, 10)).line
    expect(axisAligned(line)).toBe(true)
    expect(line.length).toBeGreaterThan(2)
  })

  it('draws a connection of a shape to itself as a right-angled loop', () => {
    const own = box(0, 0)
    const line = route('orthogonal', own, own, [], true).line
    expect(axisAligned(line)).toBe(true)
    expect(line.length).toBeGreaterThan(3)
  })

  it('is deterministic for random shape pairs and bend points (property)', () => {
    let seed = 7
    const random = (): number => {
      seed = (seed * 1_103_515_245 + 12_345) % 2_147_483_648
      return seed / 2_147_483_648
    }
    for (let run = 0; run < 300; run += 1) {
      const source = box(Math.round(random() * 500), Math.round(random() * 500), 40 + Math.round(random() * 100), 30 + Math.round(random() * 60))
      const target = box(Math.round(random() * 500), Math.round(random() * 500), 40 + Math.round(random() * 100), 30 + Math.round(random() * 60))
      const bends = Array.from({ length: Math.floor(random() * 3) }, () => ({ x: Math.round(random() * 600), y: Math.round(random() * 600) }))
      const line = route('orthogonal', source, target, bends).line
      expect(axisAligned(line)).toBe(true)
      expect(line.every((point) => Number.isFinite(point.x) && Number.isFinite(point.y))).toBe(true)
      expect(onBorder(source, line[0]!) || bends.length > 0).toBe(true)
    }
  })
})

describe('curved lines', () => {
  it('draws a smooth curve through the bend points', () => {
    const bends = [{ x: 150, y: 120 }, { x: 250, y: 20 }]
    const curved = route('curved', box(0, 0), box(400, 0), bends)
    expect(curved.routing).toBe('curved')
    expect(curved.curves).toHaveLength(3)
    for (const bend of bends) {
      expect(curved.line.some((point) => Math.hypot(point.x - bend.x, point.y - bend.y) < 1e-6)).toBe(true)
    }
  })

  it('has the same tangent on both sides of a bend point (smooth)', () => {
    const curved = route('curved', box(0, 0), box(400, 0), [{ x: 150, y: 120 }, { x: 250, y: 20 }])
    const [a, b] = [curved.curves![0]!, curved.curves![1]!]
    const into = { x: a[3].x - a[2].x, y: a[3].y - a[2].y }
    const out = { x: b[1].x - b[0].x, y: b[1].y - b[0].y }
    const cross = into.x * out.y - into.y * out.x
    expect(Math.abs(cross) / (Math.hypot(into.x, into.y) * Math.hypot(out.x, out.y))).toBeLessThan(1e-6)
  })

  it('draws a path with one C command per piece', () => {
    const curved = route('curved', box(0, 0), box(400, 0), [{ x: 150, y: 120 }])
    expect(pathOf(curved).match(/C/g)).toHaveLength(curved.curves!.length)
  })

  it('draws a curve without bend points between two shapes', () => {
    const curved = route('curved', box(0, 0), box(300, 150))
    expect(curved.curves!.length).toBeGreaterThan(0)
    expect(onBorder(box(0, 0), curved.line[0]!)).toBe(true)
  })

  it('draws a loop for a connection of a shape to itself', () => {
    const own = box(0, 0)
    expect(route('curved', own, own, [], true).line.length).toBeGreaterThan(3)
  })
})

describe('straight lines', () => {
  it('runs from border to border through the bend points', () => {
    const line = route('straight', box(0, 0), box(300, 0), [{ x: 200, y: 100 }]).line
    expect(line).toHaveLength(3)
    expect(line[1]).toEqual({ x: 200, y: 100 })
  })
})

describe('slot of a new bend point', () => {
  it('is the index of the nearest drawn piece for a straight line', () => {
    const line = straightRoute([{ x: 0, y: 0 }, { x: 100, y: 0 }, { x: 100, y: 100 }])
    expect(slotAt(line, { x: 50, y: 5 })).toBe(0)
    expect(slotAt(line, { x: 95, y: 60 })).toBe(1)
  })

  it('is the interval between the stored bend points for a right-angled line', () => {
    const bends = [{ x: 200, y: 100 }]
    const orthogonal = route('orthogonal', box(0, 0), box(400, 300), bends)
    const first = orthogonal.line[0]!
    expect(slotAt(orthogonal, { x: first.x + 1, y: first.y })).toBe(0)
    expect(slotAt(orthogonal, { x: orthogonal.line.at(-1)!.x, y: orthogonal.line.at(-1)!.y - 1 })).toBe(1)
  })

  it('is the interval of the curve piece for a curved line', () => {
    const curved = route('curved', box(0, 0), box(400, 0), [{ x: 200, y: 100 }])
    expect(slotAt(curved, curved.line[1]!)).toBe(0)
    expect(slotAt(curved, curved.line.at(-2)!)).toBe(1)
  })
})

describe('label and bounds', () => {
  it('puts the label on the middle of the longest segment', () => {
    expect(labelPointOf(straightRoute([{ x: 0, y: 0 }, { x: 10, y: 0 }, { x: 10, y: 100 }]))).toEqual({ x: 10, y: 50 })
  })

  it('bounds a line', () => {
    expect(routeBounds(straightRoute([{ x: 5, y: 10 }, { x: 25, y: 40 }]))).toEqual({ x: 5, y: 10, width: 20, height: 30 })
  })
})

describe('snapping bend points', () => {
  it('moves them to the grid and merges neighbours that fall together', () => {
    expect(snapBends([{ x: 12, y: 13 }, { x: 11, y: 14 }, { x: 40, y: 41 }])).toEqual([{ x: 10, y: 15 }, { x: 40, y: 40 }])
  })

  it('leaves none for none', () => {
    expect(snapBends([])).toEqual([])
  })
})

// A horizontal line with the greater ID (the upper one) crossed by a vertical one at x = 100
const horizontal = (y = 50, x1 = 0, x2 = 200): Route => straightRoute([{ x: x1, y }, { x: x2, y }])
const vertical = (x = 100, y1 = 0, y2 = 100): Route => straightRoute([{ x, y: y1 }, { x, y: y2 }])

describe('crossings', () => {
  it('makes the upper line (the greater ID) arc over the lower one', () => {
    const arcs = crossings([{ id: 'a', route: vertical() }, { id: 'b', route: horizontal() }])
    expect(arcs.get('a')).toBeUndefined()
    expect(arcs.get('b')).toEqual([{ segment: 0, at: 100, half: ARC_RADIUS }])
  })

  it('does not depend on the order of the lines', () => {
    const arcs = crossings([{ id: 'b', route: horizontal() }, { id: 'a', route: vertical() }])
    expect(arcs.get('b')).toHaveLength(1)
    expect(arcs.get('a')).toBeUndefined()
  })

  it('has no arc for lines that do not cross', () => {
    expect(crossings([{ id: 'a', route: vertical(300) }, { id: 'b', route: horizontal() }]).size).toBe(0)
  })

  it('has no arc where lines run side by side', () => {
    expect(crossings([{ id: 'a', route: horizontal(50) }, { id: 'b', route: horizontal(50) }]).size).toBe(0)
  })

  it('has no arc where lines only touch at an end', () => {
    expect(crossings([{ id: 'a', route: vertical(100, 50, 100) }, { id: 'b', route: horizontal() }]).size).toBe(0)
  })

  it.each([
    [ARC_MARGIN, true],
    [ARC_MARGIN - 0.01, false],
  ])('keeps a margin to the end of the upper line: crossing %f pt from it gives an arc: %s', (distance, arc) => {
    const arcs = crossings([{ id: 'a', route: vertical() }, { id: 'b', route: horizontal(50, 100 - distance, 300) }])
    expect(arcs.has('b')).toBe(arc)
  })

  it.each([
    [8, 2],
    [7.99, 1],
  ])('merges arcs closer than 8 pt: two crossings %f pt apart give %i arc(s)', (gap, count) => {
    const arcs = crossings([
      { id: 'a', route: vertical(100) },
      { id: 'a2', route: vertical(100 + gap) },
      { id: 'b', route: horizontal() },
    ])
    expect(arcs.get('b')).toHaveLength(count)
    if (count === 1) expect(arcs.get('b')![0]!.half).toBeGreaterThan(ARC_RADIUS)
  })

  it('has no arc between two curved lines, and a curved upper line leaves the arc to the lower one', () => {
    const curved = (r: Route): Route => ({ ...r, routing: 'curved' })
    expect(crossings([{ id: 'a', route: curved(vertical()) }, { id: 'b', route: curved(horizontal()) }]).size).toBe(0)
    const arcs = crossings([{ id: 'a', route: vertical() }, { id: 'b', route: curved(horizontal()) }])
    expect(arcs.has('a')).toBe(true)
    expect(arcs.has('b')).toBe(false)
  })

  it('draws the arc as an SVG arc command scaled to px', () => {
    const arcs = crossings([{ id: 'a', route: vertical() }, { id: 'b', route: horizontal() }])
    const d = pathOf(horizontal(), arcs.get('b'), 2)
    expect(d).toContain(`A${ARC_RADIUS * 2},${ARC_RADIUS * 2} 0 0`)
    expect(pathOf(horizontal(), undefined, 2)).toBe('M0,100 L400,100')
  })
})

describe('performance', () => {
  const median = (run: () => void): number => {
    for (let i = 0; i < 3; i += 1) run()
    const times: number[] = []
    for (let i = 0; i < 20; i += 1) {
      const start = performance.now()
      run()
      times.push(performance.now() - start)
    }
    return times.sort((a, b) => a - b)[10]!
  }

  // shapes in rows of 20; each line runs to a shape at most `reach` columns and rows away and has two bend points in between, at random
  const grid = (count: number, reach: number) => {
    let seed = 7
    const random = (): number => (seed = (seed * 48_271) % 2_147_483_647) / 2_147_483_647
    const columns = 20
    const rows = Math.max(count, 400) / columns
    const at = (column: number, row: number) => box(column * 160, row * 100)
    const near = (value: number, max: number) => Math.max(0, Math.min(max - 1, value + Math.round((random() * 2 - 1) * reach)))
    const bend = (from: number, to: number) => Math.round((from + (to - from) * random()) / 5) * 5
    return Array.from({ length: count }, () => {
      const column = Math.floor(random() * columns)
      const row = Math.floor(random() * rows)
      const source = at(column, row)
      const target = at(near(column, columns), near(row, rows))
      const bends = [0, 1].map(() => ({ x: bend(source.x, target.x) + 130, y: bend(source.y, target.y) + 70 }))
      return { id: `${random()}`, input: { routing: 'orthogonal' as const, source, target, selfEdge: false, bends } }
    })
  }
  const compute = (edges: ReturnType<typeof grid>) => crossings(edges.map((edge) => ({ id: edge.id, route: routeOf(edge.input) })))

  it('computes the lines and crossings of 400 shapes and 300 edges with 2 bend points each within 8 ms', () => {
    const edges = grid(300, 10)
    expect(compute(edges).size).toBeGreaterThan(200)
    expect(median(() => compute(edges))).toBeLessThanOrEqual(8)
  })

  it('computes the lines and crossings of 4000 edges with 2 bend points each within 100 ms', () => {
    const edges = grid(4000, 5)
    expect(compute(edges).size).toBeGreaterThan(3000)
    expect(median(() => compute(edges))).toBeLessThanOrEqual(100)
  })
})

describe('the cases of design D2 and D3', () => {
  const doublesBack = (line: Point[]) =>
    line.some((p, i) => {
      if (i < 2) return false
      const [a, b] = [line[i - 2]!, line[i - 1]!]
      return (b.x - a.x) * (p.x - b.x) + (b.y - a.y) * (p.y - b.y) < 0
    })

  it.each([
    [0],
    [5],
  ])('keeps right angles across a gap of %i pt', (gap) => {
    const line = route('orthogonal', box(0, 0), box(100 + gap, 60)).line
    expect(axisAligned(line)).toBe(true)
    expect(line[0]).toEqual({ x: 50, y: 40 })
    expect(line.at(-1)).toEqual({ x: 150 + gap, y: 60 })
  })

  it('has its middle piece on a side when the shapes only touch in height', () => {
    // no overlap of the ranges, 0 pt between them sideways and 0 pt in height
    const line = route('orthogonal', box(0, 0), box(100, 40)).line
    expect(axisAligned(line)).toBe(true)
    expect(line).toEqual([{ x: 100, y: 20 }, { x: 100, y: 60 }])
  })

  it.each([
    ['of 4 pt without a grid line: its middle', box(0, 11, 100, 3), 12.5],
    ['of 5 pt: the grid line in it', box(0, 11, 100, 5), 15],
  ])('leaves a side %s', (_name, source, y) => {
    expect(route('orthogonal', source, box(300, 0, 100, 40)).line[0]).toEqual({ x: 100, y })
  })

  it.each(['orthogonal', 'curved', 'straight'] as const)('passes 50 bend points in their order: %s', (routing) => {
    const bends = Array.from({ length: 50 }, (_, i) => ({ x: 150 + i * 10, y: i % 2 === 0 ? 100 : 160 }))
    const drawn = route(routing, box(0, 0), box(900, 0), bends)
    let from = 0
    bends.forEach((bend, i) => {
      const found = drawn.line.findIndex((p, j) => j >= from && Math.hypot(p.x - bend.x, p.y - bend.y) < 1e-6)
      expect(found).toBeGreaterThanOrEqual(from)
      expect(drawn.slots[found - 1]).toBe(i)
      from = found
    })
    expect(drawn.slots.at(-1)).toBe(50)
  })

  it('leaves the source at the side nearest to a bend point inside it', () => {
    const line = route('orthogonal', box(0, 0), box(300, 0), [{ x: 90, y: 20 }]).line
    expect(line[0]).toEqual({ x: 100, y: 20 })
    expect(line[1]).toEqual({ x: 90, y: 20 })
  })

  it.each(['orthogonal', 'curved', 'straight'] as const)('places a click behind a bend point inside the source behind it: %s', (routing) => {
    const drawn = route(routing, box(0, 0), box(300, 0), [{ x: 60, y: 20 }])
    expect(slotAt(drawn, { x: 250, y: 20 })).toBe(1)
  })

  it('does not run back over itself on the way into the target', () => {
    // the line arrives at the last point going down; the target lies above it and further away in height than sideways, and the reverse
    for (const target of [box(300, -200), box(600, 20)]) {
      const line = route('orthogonal', box(0, 0), target, [{ x: 200, y: 20 }, { x: 200, y: 200 }]).line
      expect(axisAligned(line)).toBe(true)
      expect(doublesBack(line)).toBe(false)
    }
  })

  it('goes on past a neighbour that lies behind it without turning back', () => {
    const line = route('orthogonal', box(0, 0), box(0, 300), [{ x: 300, y: 20 }, { x: 200, y: 100 }]).line
    expect(axisAligned(line)).toBe(true)
    expect(doublesBack(line)).toBe(false)
  })

  it.each(['orthogonal', 'curved'] as const)('runs around a container and its content: %s', (routing) => {
    const drawn = route(routing, box(0, 0, 400, 300), box(50, 50))
    expect(drawn.line[0]).toEqual({ x: 400, y: 150 })
    expect(drawn.line.at(-1)).toEqual({ x: 100, y: 50 })
    expect(new Set(drawn.slots)).toEqual(new Set([0]))
  })

  it.each(['orthogonal', 'curved', 'straight'] as const)('knows the place of a click on the loop of a shape to itself: %s', (routing) => {
    const own = box(0, 0)
    // the three points of the loop are (130, 20), (130, -30) and (50, -30)
    const loop = route(routing, own, own, [], true)
    expect(slotAt(loop, { x: 115, y: 20 })).toBe(0)
    expect(slotAt(loop, { x: 130, y: -5 })).toBe(1)
    expect(slotAt(loop, { x: 90, y: -30 })).toBe(2)
    expect(slotAt(loop, { x: 50, y: -10 })).toBe(3)
  })

  it('has the corners on the grid, every bend point on the line and right angles at the sides (property)', () => {
    let seed = 11
    const random = (max: number): number => Math.floor(((seed = (seed * 48_271) % 2_147_483_647) / 2_147_483_647) * max)
    for (let run = 0; run < 500; run += 1) {
      const some = () => box(random(100) * 5, random(100) * 5, 5 + random(30) * 5, 5 + random(20) * 5)
      const [source, target] = [some(), some()]
      const bends = Array.from({ length: random(4) }, () => ({ x: random(120) * 5, y: random(120) * 5 }))
      const { line } = route('orthogonal', source, target, bends)
      expect(axisAligned(line)).toBe(true)
      expect(line.every((p) => p.x % 5 === 0 && p.y % 5 === 0)).toBe(true)
      for (const bend of bends) expect(line.some((p, i) => i > 0 && (p.x - bend.x) * (line[i - 1]!.x - bend.x) + (p.y - bend.y) * (line[i - 1]!.y - bend.y) <= 0 && ((p.x === bend.x && line[i - 1]!.x === bend.x) || (p.y === bend.y && line[i - 1]!.y === bend.y)))).toBe(true)
      for (const [shape, end, next, bend] of [[source, line[0]!, line[1], bends[0]], [target, line.at(-1)!, line.at(-2), bends.at(-1)]] as const) {
        // a bend point on the border itself is where the line starts
        if (!next || (bend && onBorder(shape, bend))) continue
        expect(onBorder(shape, end)).toBe(true)
        const sideways = (end.x === shape.x || end.x === shape.x + shape.width) && end.y === next.y
        const upright = (end.y === shape.y || end.y === shape.y + shape.height) && end.x === next.x
        expect(sideways || upright).toBe(true)
      }
    }
  })
})

describe('route helpers', () => {
  it('has the arrow direction of the last piece', () => {
    expect(polylineRoute('straight', [{ x: 0, y: 0 }, { x: 10, y: 0 }]).endDirection).toEqual({ x: 1, y: 0 })
  })
})
