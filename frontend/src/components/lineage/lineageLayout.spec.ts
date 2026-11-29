import { describe, expect, it } from 'vitest'
import type { LineageEdge, LineageNode, LineageResult } from '../../api/lineage'
import { COLUMN_WIDTH, cycleEdgeIds, flowLabel, layers, layoutLineage, ROW_HEIGHT, type LabelTexts } from './lineageLayout'

const TEXTS: LabelTexts = { more: (count) => `+${count}`, moreOrMore: (count) => `+${count} or more`, restricted: 'Restricted' }

function node(id: number, name: string, roles: LineageNode['roles'] = ['intermediate'], depth = 0): LineageNode {
  return { id, name, metatypeId: 'aaaaaaaa-0000-4000-8000-000000000001', roles, depth, impact: false }
}

function flow(id: number, source: number, target: number, carried: string[] = ['Customer Master'], truncated = false): LineageEdge {
  return {
    id,
    kind: 'data-flow',
    metatypeId: 'bbbbbbbb-0000-4000-8000-000000000001',
    sourceId: source,
    targetId: target,
    carriedBy: carried.map((name, index) => ({ connectionId: id * 100 + index, dataObjectId: 900 + index, dataObjectName: name })),
    carriedByTruncated: truncated,
    transformationRestricted: false,
  }
}

function result(nodes: LineageNode[], edges: LineageEdge[], direction: LineageResult['direction'] = 'downstream'): LineageResult {
  return { start: { id: 900, name: 'Customer Master', metatypeId: 'cccccccc-0000-4000-8000-000000000001' }, direction, cycleDetected: false, truncated: false, nodes, edges, paths: [] }
}

describe('layoutLineage', () => {
  // the chain SAP ERP -> DWH -> BI Tool, for every direction the flows run from left to right
  it.each(['downstream', 'upstream'] as const)('lays a chain out from left to right for %s', (direction) => {
    const nodes = [node(1, 'SAP ERP', ['origin']), node(2, 'DWH'), node(3, 'BI Tool', ['sink'])]
    const layout = layoutLineage(result(nodes, [flow(10, 1, 2), flow(11, 2, 3)], direction), TEXTS)
    expect(layout.nodes.map((entry) => [entry.name, entry.column, entry.x])).toEqual([
      ['SAP ERP', 0, 0],
      ['DWH', 1, COLUMN_WIDTH],
      ['BI Tool', 2, 2 * COLUMN_WIDTH],
    ])
    expect(layout.nodes[0]!.origin).toBe(true)
    expect(layout.nodes[2]!.sink).toBe(true)
    expect(layout.edges.map((edge) => edge.label)).toEqual(['Customer Master', 'Customer Master'])
  })

  it('orders the rows of a column by name ignoring case, then ID, and is deterministic', () => {
    const nodes = [node(3, 'beta'), node(2, 'Alpha'), node(5, 'alpha'), node(4, 'Gamma')]
    const edges = [flow(10, 2, 4), flow(11, 3, 4), flow(12, 5, 4)]
    const first = layoutLineage(result(nodes, edges), TEXTS)
    const column0 = first.nodes.filter((entry) => entry.column === 0)
    expect(column0.map((entry) => [entry.id, entry.row, entry.y])).toEqual([
      [2, 0, 0],
      [5, 1, ROW_HEIGHT],
      [3, 2, 2 * ROW_HEIGHT],
    ])
    expect(layoutLineage(result([...nodes].reverse(), edges), TEXTS).nodes).toEqual(first.nodes)
  })

  it('leaves the edges of a cycle out of the layering and marks them', () => {
    const nodes = [node(1, 'A'), node(2, 'B'), node(3, 'C'), node(4, 'D')]
    const edges = [flow(10, 1, 2), flow(11, 2, 3), flow(12, 3, 1), flow(13, 3, 4)]
    const layout = layoutLineage(result(nodes, edges), TEXTS)
    expect([...layout.cycleEdges].sort()).toEqual([10, 11, 12])
    expect(layout.edges.filter((edge) => edge.cycle).map((edge) => edge.id)).toEqual([10, 11, 12])
    // the cycle nodes share the first column, D follows the cycle
    expect(layout.nodes.find((entry) => entry.name === 'D')!.column).toBe(1)
    expect(layout.nodes.filter((entry) => entry.column === 0)).toHaveLength(3)
  })

  it('draws the start only when an edge names it and marks it', () => {
    const task = node(7, 'Review order', ['reader'])
    const association: LineageEdge = { id: 20, kind: 'data-input', metatypeId: 'dddddddd-0000-4000-8000-000000000001', sourceId: 900, targetId: 7, carriedBy: [], carriedByTruncated: false, transformationRestricted: false }
    const named = layoutLineage(result([task], [association]), TEXTS)
    expect(named.nodes.map((entry) => [entry.name, entry.start, entry.task])).toEqual([
      ['Customer Master', true, false],
      ['Review order', false, true],
    ])
    expect(named.edges[0]!.dashed).toBe(true)
    const unnamed = layoutLineage(result([node(1, 'A'), node(2, 'B')], [flow(10, 1, 2)]), TEXTS)
    expect(unnamed.nodes.some((entry) => entry.start)).toBe(false)
  })

  it('labels an output association by its transformation type or "Restricted"', () => {
    const output = (restricted: boolean, type?: string): LineageEdge => ({ id: 30, kind: 'data-output', metatypeId: 'dddddddd-0000-4000-8000-000000000002', sourceId: 7, targetId: 900, carriedBy: [], carriedByTruncated: false, transformationRestricted: restricted, transformationType: type })
    const task = node(7, 'Review order', ['writer'])
    expect(layoutLineage(result([task], [output(false, 'enrich')]), TEXTS).edges[0]!.label).toBe('enrich')
    expect(layoutLineage(result([task], [output(true)]), TEXTS).edges[0]!.label).toBe('Restricted')
  })

  // the cap: 500 nodes are all drawn, the 501st goes into the table
  it.each([
    [500, 500, 0],
    [501, 500, 1],
  ])('draws at most 500 nodes: %i nodes give %i drawn and %i in the table', (count, drawn, listed) => {
    const nodes = Array.from({ length: count }, (_, index) => node(index + 1, `Node ${String(index + 1).padStart(4, '0')}`))
    const layout = layoutLineage(result(nodes, [flow(10, 1, count)]), TEXTS)
    expect(layout.nodes).toHaveLength(drawn)
    expect(layout.rest).toHaveLength(listed)
    // the edge to the node beyond the cap is not drawn
    expect(layout.edges).toHaveLength(count > 500 ? 0 : 1)
  })
})

describe('flowLabel', () => {
  it.each([
    [['A'], false, 'A'],
    [['A', 'B'], false, 'A, B'],
    [['A', 'B', 'C'], false, 'A, B +1'],
    [['A', 'B', 'C', 'D', 'E'], false, 'A, B +3'],
    [['A', 'B'], true, 'A, B +1 or more'],
    [[], false, ''],
  ])('names %j (truncated %s) as "%s"', (names, truncated, expected) => {
    expect(flowLabel(flow(1, 1, 2, names, truncated), TEXTS)).toBe(expected)
  })
})

describe('cycles and layers', () => {
  it('finds no cycle in a chain and a cycle of two nodes', () => {
    expect(cycleEdgeIds([1, 2, 3], [{ id: 1, source: 1, target: 2 }, { id: 2, source: 2, target: 3 }]).size).toBe(0)
    expect([...cycleEdgeIds([1, 2], [{ id: 1, source: 1, target: 2 }, { id: 2, source: 2, target: 1 }])].sort()).toEqual([1, 2])
  })

  it('treats an edge of a node to itself as a cycle', () => {
    expect([...cycleEdgeIds([1], [{ id: 1, source: 1, target: 1 }])]).toEqual([1])
  })

  it('takes the longest path for the column', () => {
    const column = layers([1, 2, 3], [{ source: 1, target: 2 }, { source: 2, target: 3 }, { source: 1, target: 3 }])
    expect([...column.entries()]).toEqual([[1, 0], [2, 1], [3, 2]])
  })

  it('handles a chain of 3000 nodes without exhausting the stack', () => {
    const ids = Array.from({ length: 3000 }, (_, index) => index + 1)
    const edges = ids.slice(1).map((id) => ({ id, source: id - 1, target: id }))
    expect(cycleEdgeIds(ids, edges).size).toBe(0)
  })
})
