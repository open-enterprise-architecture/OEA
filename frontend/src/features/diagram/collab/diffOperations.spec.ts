import { describe, expect, it } from 'vitest'
import type { DiagramViewWrite } from '../api/diagramView'
import { inBatches, INLINE_VALUE_BYTES, operationsBetween, utf8Bytes } from './diffOperations'

// spec diagram/diagram-co-editing "Operations of a gesture" (US-162; design D2, D11 of us-162-diagram-co-editing)

const shape = (id: string, x: number, extra: object = {}) => ({ id, entityId: 5, x, y: 0, width: 90, height: 30, collapsed: false, orientation: 'horizontal' as const, ...extra })
const request = (overrides: Partial<DiagramViewWrite> = {}): DiagramViewWrite => ({ shapes: [shape('s1', 0)], newEntities: [], edges: [], ...overrides }) as DiagramViewWrite

describe('operationsBetween', () => {
  it('has nothing for an unchanged candidate', () => {
    expect(operationsBetween(request(), request())).toEqual([])
  })

  it('names only the changed attribute of a moved shape', () => {
    expect(operationsBetween(request(), request({ shapes: [shape('s1', 40)] }) as DiagramViewWrite)).toEqual([{ kind: 'shape.set', target: 's1', x: 40 }])
  })

  it('adds a shape after the creation of its new entity and removes a shape last', () => {
    const next = request({
      shapes: [shape('s2', 5, { entityId: undefined, newEntityKey: 'k1' })],
      newEntities: [{ key: 'k1', metatypeId: 'm1', name: 'Billing', properties: [{ propertyDefId: 'p1', value: 'x' }] }],
    } as Partial<DiagramViewWrite>)
    const ops = operationsBetween(request(), next) as unknown as { kind: string }[]
    expect(ops.map((op) => op.kind)).toEqual(['entity.create', 'shape.add', 'shape.remove'])
    expect(ops[0]).toMatchObject({ target: 'k1', newEntityKey: 'k1', values: [{ propertyDefId: 'p1', value: 'x' }] })
  })

  it('writes one operation per changed field of an entity and a valueRef for an uploaded value', () => {
    const next = request({
      entityUpdates: [{ entityId: 5, expectedVersion: 1, name: 'New', properties: [{ propertyDefId: 'p1', value: 'big' }] }],
    } as Partial<DiagramViewWrite>)
    const ops = operationsBetween(request(), next, { valueRefs: new Map([['5|p1', 'token-1']]) })
    expect(ops).toEqual([
      { kind: 'entity.set', target: '5', attribute: 'name', value: 'New' },
      { kind: 'entity.set', target: '5', attribute: 'value:p1', valueRef: 'token-1' },
    ])
  })

  it('removes an edge and a line and draws a new edge with its points', () => {
    const before = request({ edges: [{ id: 'e1', connectionId: 9, sourceShapeId: 's1', targetShapeId: 's2', points: [], routing: 'straight' }] } as Partial<DiagramViewWrite>)
    const after = request({ edges: [{ id: 'e2', connectionId: 10, sourceShapeId: 's1', targetShapeId: 's2', points: [{ x: 1, y: 2 }], routing: 'orthogonal' }] } as Partial<DiagramViewWrite>)
    expect(operationsBetween(before, after).map((op) => (op as unknown as { kind: string }).kind)).toEqual(['edge.add', 'edge.remove'])
  })
})

describe('the limits of a gesture', () => {
  it('cuts 1000 operations into batches of 500: 500 stay one batch and 501 become two', () => {
    expect(inBatches(Array.from({ length: 500 }, (_, i) => i))).toHaveLength(1)
    expect(inBatches(Array.from({ length: 501 }, (_, i) => i)).map((batch) => batch.length)).toEqual([500, 1])
  })

  it('counts a value in UTF-8 bytes: 16,384 bytes are inline, one more is uploaded', () => {
    expect(utf8Bytes('a'.repeat(INLINE_VALUE_BYTES))).toBe(16_384)
    expect(utf8Bytes('ä'.repeat(8192))).toBe(16_384)
    expect(utf8Bytes('a'.repeat(INLINE_VALUE_BYTES) + 'a')).toBeGreaterThan(INLINE_VALUE_BYTES)
  })

  describe('the course of an edge (US-122)', () => {
    const edgeOf = (routing: string, points: { x: number; y: number }[] = []) => ({ id: 'e1', connectionId: 9, sourceShapeId: 's1', targetShapeId: 's2', points, routing })
    const diff = (before: ReturnType<typeof edgeOf>, after: ReturnType<typeof edgeOf>) =>
      operationsBetween(request({ edges: [before] } as unknown as Partial<DiagramViewWrite>), request({ edges: [after] } as unknown as Partial<DiagramViewWrite>))

    it('writes the course of a new edge', () => {
      const ops = operationsBetween(request(), request({ edges: [edgeOf('curved', [{ x: 1, y: 2 }])] } as unknown as Partial<DiagramViewWrite>))
      expect(ops).toEqual([{ kind: 'edge.add', target: 'e1', connectionId: 9, sourceShapeId: 's1', targetShapeId: 's2', points: [{ x: 1, y: 2 }], routing: 'curved' }])
    })

    it('names only the course when only the course changed', () => {
      expect(diff(edgeOf('straight', [{ x: 1, y: 2 }]), edgeOf('curved', [{ x: 1, y: 2 }]))).toEqual([{ kind: 'edge.set', target: 'e1', routing: 'curved' }])
    })

    it('names only the points when only the points changed', () => {
      expect(diff(edgeOf('curved'), edgeOf('curved', [{ x: 5, y: 5 }]))).toEqual([{ kind: 'edge.set', target: 'e1', points: [{ x: 5, y: 5 }] }])
    })

    it('names both when both changed, and nothing when nothing changed', () => {
      expect(diff(edgeOf('straight', [{ x: 1, y: 2 }]), edgeOf('orthogonal', [{ x: 5, y: 5 }]))).toEqual([{ kind: 'edge.set', target: 'e1', points: [{ x: 5, y: 5 }], routing: 'orthogonal' }])
      expect(diff(edgeOf('straight'), edgeOf('straight'))).toEqual([])
    })
  })
})
