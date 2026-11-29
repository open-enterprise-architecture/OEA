import type { LineageEdge, LineageNode, LineageResult } from '../../api/lineage'
import { LINEAGE_LIMITS } from '../../api/lineage'

// The layered layout of the lineage graph (SCR-023; design D3 of us-066-lineage-view), without a layout library:
// the nodes lie in columns by the longest path along the edges, so that the flows run from left to right for every
// direction; the edges inside a cycle are left out of the layering; the rows of a column are ordered by name ignoring
// case, then ID. The layout is deterministic: the same result gives the same positions.

/** The distance of the columns and rows, in px. */
export const COLUMN_WIDTH = 420
export const ROW_HEIGHT = 120

/** A node of the graph. */
export interface LayoutNode {
  id: number
  name: string
  metatypeId?: string
  column: number
  row: number
  x: number
  y: number
  /** a task reads or writes a data object: drawn as a rounded box */
  task: boolean
  start: boolean
  origin: boolean
  sink: boolean
  impact: boolean
  roles: string[]
}

/** An edge of the graph with its label. */
export interface LayoutEdge {
  id: number
  source: number
  target: number
  label: string
  /** a data association is dashed */
  dashed: boolean
  /** the edge lies inside a cycle */
  cycle: boolean
  kind: LineageEdge['kind']
}

export interface Layout {
  nodes: LayoutNode[]
  edges: LayoutEdge[]
  /** the nodes beyond the cap, listed in a table */
  rest: LineageNode[]
  cycleEdges: Set<number>
}

/** The most data objects named on an arrow. */
const NAMED = 2

/** The name of a data flow: its first two carried data objects and "+N", or "+N or more" when the list was cut. */
export function flowLabel(edge: LineageEdge, texts: { more: (count: number) => string; moreOrMore: (count: number) => string }): string {
  const names = edge.carriedBy.map((carried) => carried.dataObjectName)
  const shown = names.slice(0, NAMED).join(', ')
  const rest = names.length - NAMED
  if (edge.carriedByTruncated) return `${shown}${shown ? ' ' : ''}${texts.moreOrMore(Math.max(rest, 0) + 1)}`.trim()
  return rest > 0 ? `${shown} ${texts.more(rest)}` : shown
}

/** The label of an edge: the carried data objects, or the transformation type of an output association. */
function labelOf(edge: LineageEdge, texts: LabelTexts): string {
  if (edge.kind === 'data-flow') return flowLabel(edge, texts)
  if (edge.kind === 'data-output') return edge.transformationRestricted ? texts.restricted : (edge.transformationType ?? '')
  return ''
}

/** The words of the labels, from the I18N bundle. */
export interface LabelTexts {
  more: (count: number) => string
  moreOrMore: (count: number) => string
  restricted: string
}

/** The edges inside a strongly connected component of more than one node, and the edges of a node to itself. */
export function cycleEdgeIds(nodeIds: number[], edges: { id: number; source: number; target: number }[]): Set<number> {
  const out = new Map<number, number[]>()
  nodeIds.forEach((id) => out.set(id, []))
  edges.forEach((edge) => {
    if (out.has(edge.source) && out.has(edge.target)) out.get(edge.source)!.push(edge.target)
  })
  const index = new Map<number, number>()
  const low = new Map<number, number>()
  const component = new Map<number, number>()
  const stack: number[] = []
  const onStack = new Set<number>()
  let counter = 0
  let components = 0
  const sizes = new Map<number, number>()
  // an iterative Tarjan, so that a long chain cannot exhaust the call stack
  for (const root of nodeIds) {
    if (index.has(root)) continue
    const work: { node: number; next: number }[] = [{ node: root, next: 0 }]
    index.set(root, counter)
    low.set(root, counter)
    counter++
    stack.push(root)
    onStack.add(root)
    while (work.length > 0) {
      const frame = work[work.length - 1]!
      const successors = out.get(frame.node)!
      if (frame.next < successors.length) {
        const next = successors[frame.next++]!
        if (!index.has(next)) {
          index.set(next, counter)
          low.set(next, counter)
          counter++
          stack.push(next)
          onStack.add(next)
          work.push({ node: next, next: 0 })
        } else if (onStack.has(next)) {
          low.set(frame.node, Math.min(low.get(frame.node)!, index.get(next)!))
        }
      } else {
        work.pop()
        const parent = work[work.length - 1]
        if (parent) low.set(parent.node, Math.min(low.get(parent.node)!, low.get(frame.node)!))
        if (low.get(frame.node) === index.get(frame.node)) {
          let size = 0
          let member: number
          do {
            member = stack.pop()!
            onStack.delete(member)
            component.set(member, components)
            size++
          } while (member !== frame.node)
          sizes.set(components, size)
          components++
        }
      }
    }
  }
  const cycle = new Set<number>()
  for (const edge of edges) {
    if (!component.has(edge.source) || !component.has(edge.target)) continue
    if (edge.source === edge.target || (component.get(edge.source) === component.get(edge.target) && (sizes.get(component.get(edge.source)!) ?? 0) > 1)) {
      cycle.add(edge.id)
    }
  }
  return cycle
}

/** The columns by the longest path along the edges that are no cycle edges; a node without such an edge is in column 0. */
export function layers(nodeIds: number[], edges: { source: number; target: number }[]): Map<number, number> {
  const column = new Map<number, number>(nodeIds.map((id) => [id, 0]))
  const incoming = new Map<number, number>(nodeIds.map((id) => [id, 0]))
  const out = new Map<number, number[]>(nodeIds.map((id) => [id, []]))
  edges.forEach((edge) => {
    out.get(edge.source)?.push(edge.target)
    incoming.set(edge.target, (incoming.get(edge.target) ?? 0) + 1)
  })
  const ready = nodeIds.filter((id) => incoming.get(id) === 0)
  while (ready.length > 0) {
    const node = ready.shift()!
    for (const next of out.get(node) ?? []) {
      column.set(next, Math.max(column.get(next)!, column.get(node)! + 1))
      incoming.set(next, incoming.get(next)! - 1)
      if (incoming.get(next) === 0) ready.push(next)
    }
  }
  return column
}

function byName(a: { name: string; id: number }, b: { name: string; id: number }): number {
  return a.name.toLowerCase().localeCompare(b.name.toLowerCase()) || a.id - b.id
}

/**
 * The layout of a lineage result: the first {@code cap} nodes in the order of the result are drawn, with the start
 * when an edge names it and the edges among them; the others are returned in `rest`.
 */
export function layoutLineage(result: LineageResult, texts: LabelTexts, cap: number = LINEAGE_LIMITS.nodesDrawn): Layout {
  const kept = result.nodes.slice(0, cap)
  const rest = result.nodes.slice(cap)
  const startNamed = result.edges.some((edge) => edge.sourceId === result.start.id || edge.targetId === result.start.id)
  const drawnIds = new Set<number>(kept.map((node) => node.id))
  if (startNamed) drawnIds.add(result.start.id)
  const edges = result.edges.filter((edge) => drawnIds.has(edge.sourceId) && drawnIds.has(edge.targetId))
  const ids = [...drawnIds]
  const cycleEdges = cycleEdgeIds(ids, edges.map((edge) => ({ id: edge.id, source: edge.sourceId, target: edge.targetId })))
  const column = layers(
    ids,
    edges.filter((edge) => !cycleEdges.has(edge.id)).map((edge) => ({ source: edge.sourceId, target: edge.targetId })),
  )
  const draw: Omit<LayoutNode, 'row' | 'x' | 'y'>[] = []
  if (startNamed) {
    draw.push({
      id: result.start.id,
      name: result.start.name,
      metatypeId: result.start.metatypeId,
      column: column.get(result.start.id)!,
      task: false,
      start: true,
      origin: false,
      sink: false,
      impact: false,
      roles: [],
    })
  }
  kept.forEach((node) =>
    draw.push({
      id: node.id,
      name: node.name,
      metatypeId: node.metatypeId,
      column: column.get(node.id)!,
      task: node.roles.includes('reader') || node.roles.includes('writer'),
      start: false,
      origin: node.roles.includes('origin'),
      sink: node.roles.includes('sink'),
      impact: node.impact,
      roles: [...node.roles],
    }),
  )
  const rows = new Map<number, number>()
  const nodes: LayoutNode[] = [...draw]
    .sort((a, b) => a.column - b.column || byName(a, b))
    .map((node) => {
      const row = rows.get(node.column) ?? 0
      rows.set(node.column, row + 1)
      return { ...node, row, x: node.column * COLUMN_WIDTH, y: row * ROW_HEIGHT }
    })
  return {
    nodes,
    edges: edges.map((edge) => ({
      id: edge.id,
      source: edge.sourceId,
      target: edge.targetId,
      label: labelOf(edge, texts),
      dashed: edge.kind !== 'data-flow',
      cycle: cycleEdges.has(edge.id),
      kind: edge.kind,
    })),
    rest,
    cycleEdges,
  }
}
