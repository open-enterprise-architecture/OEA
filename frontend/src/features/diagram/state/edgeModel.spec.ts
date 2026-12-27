import { describe, expect, it } from 'vitest'
import { CANVAS_LIMITS, type AllowedConnectionResult } from '../api/diagramView'
import { BPMN_TYPES, bpmnView } from '../../../test/bpmn'
import {
  allowedConnections,
  diagramView,
  edge,
  METATYPE_ASSOCIATION,
  METATYPE_COMPONENT,
  METATYPE_FLOW,
  METATYPE_PROCESS,
  shape,
} from '../../../test/diagrams'
import { applyEdit, fromView, hasUnsavedChanges, isEdgeUnsaved, rejectedShapes, writeRequest, type CanvasShape } from './canvasModel'
import {
  addBendPoint,
  applyNewConnectionEdit,
  borderPoint,
  connectedCenter,
  connectedOptions,
  connectionLength,
  connectionOptions,
  edgeBends,
  edgeBlock,
  edgeLabel,
  edgeLine,
  edgeSubject,
  fromViewEdge,
  insertionIndex,
  labelPoint,
  moveBendPoint,
  newEdge,
  nudgeBendPoint,
  removeBendPoint,
  withoutShapeEdges,
  type CanvasEdge,
} from './edgeModel'

// The edges of the canvas editor in pt (spec diagram/diagram-connections)
describe('edgeModel', () => {
  const view = diagramView()
  const ERP = shape({ id: 's1', x: 0, y: 0, width: 100, height: 40 })
  const CRM = shape({ id: 's2', entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 300, y: 0, width: 100, height: 40 })
  const shapes = [ERP, CRM].map(fromView)
  const drawn = (overrides: Partial<CanvasEdge> = {}): CanvasEdge => ({ ...fromViewEdge(edge({ sourceShapeId: 's1', targetShapeId: 's2' })), ...overrides })

  it('takes the length of a connection type from the viewpoint: the stored length, else 90 pt', () => {
    expect(connectionLength(view, METATYPE_FLOW)).toBe(150)
    expect(connectionLength(view, METATYPE_ASSOCIATION)).toBe(90)
    expect(connectionLength(view, 'c1000000-0000-4000-8000-0000000000ff')).toBe(90)
  })

  describe('connection types of a drawn line', () => {
    it('offers none when the metamodel allows none between the metatypes', () => {
      expect(connectionOptions(view, allowedConnections(METATYPE_PROCESS, METATYPE_PROCESS))).toEqual([])
    })

    it('offers the one type of a pair', () => {
      expect(connectionOptions(view, allowedConnections(METATYPE_COMPONENT, METATYPE_PROCESS))).toEqual([{ metatypeId: METATYPE_FLOW, name: 'Flow', reversed: false }])
    })

    it('offers several types, and leaves out one that the viewpoint does not allow', () => {
      const result = allowedConnections(METATYPE_COMPONENT, METATYPE_COMPONENT)
      expect(connectionOptions(view, result).map((option) => option.name)).toEqual(['Flow', 'Association'])
      const narrow = { ...view, viewpoint: { ...view.viewpoint, allowedRelations: view.viewpoint.allowedRelations.filter((type) => type.id === METATYPE_ASSOCIATION) } }
      expect(connectionOptions(narrow, result).map((option) => option.name)).toEqual(['Association'])
    })

    it('reverses a type that runs only from the target to the source', () => {
      expect(connectionOptions(view, allowedConnections(METATYPE_PROCESS, METATYPE_COMPONENT))).toEqual([{ metatypeId: METATYPE_FLOW, name: 'Flow', reversed: true }])
    })
  })

  describe('connected element', () => {
    it('offers the allowed types from the source, sorted by connection and target name', () => {
      const results = new Map([
        [METATYPE_COMPONENT, allowedConnections(METATYPE_COMPONENT, METATYPE_COMPONENT)],
        [METATYPE_PROCESS, allowedConnections(METATYPE_COMPONENT, METATYPE_PROCESS)],
      ])
      expect(connectedOptions(view, results).map((option) => `${option.connection.name} -> ${option.target.name}`)).toEqual([
        'Association -> Application Component',
        'Flow -> Application Component',
        'Flow -> Business Process',
      ])
    })

    it('leaves out a type that runs only towards the source', () => {
      const results = new Map([[METATYPE_COMPONENT, allowedConnections(METATYPE_PROCESS, METATYPE_COMPONENT)]])
      expect(connectedOptions(view, results)).toEqual([])
    })

    it.each([
      [150, 100 + 150 + 60],
      [90, 100 + 90 + 60],
    ])('places the new element with a gap of %i pt between the borders, vertically centered', (length, centerX) => {
      expect(connectedCenter(shapes[0]!, length, { width: 120, height: 40 })).toEqual({ x: centerX, y: 20 })
    })
  })

  describe('limits', () => {
    const many = (count: number, forNew = false): CanvasEdge[] =>
      Array.from({ length: count }, (_, index) => ({ ...drawn({ id: `e${index}` }), ...(forNew ? { newConnection: { key: `k${index}`, metatypeId: METATYPE_FLOW } } : {}) }))

    it.each([
      [CANVAS_LIMITS.edges - 1, undefined],
      [CANVAS_LIMITS.edges, 'edges'],
    ])('with %i edges the next one is %s', (count, block) => {
      expect(edgeBlock(many(count), false)).toBe(block)
    })

    it.each([
      [CANVAS_LIMITS.newConnections - 1, undefined],
      [CANVAS_LIMITS.newConnections, 'new'],
    ])('with %i new connections the next new one is %s', (count, block) => {
      expect(edgeBlock(many(count, true), true)).toBe(block)
      // an existing connection is not limited by the number of new ones
      expect(edgeBlock(many(count, true), false)).toBeUndefined()
    })

    it('blocks adding several edges at once beyond 4000', () => {
      expect(edgeBlock(many(3998), false, 2)).toBeUndefined()
      expect(edgeBlock(many(3998), false, 3)).toBe('edges')
    })

    it.each([
      [CANVAS_LIMITS.bendPoints - 1, true],
      [CANVAS_LIMITS.bendPoints, false],
    ])('accepts a bend point on an edge with %i bend points: %s', (count, accepted) => {
      const points = Array.from({ length: count }, (_, index) => ({ x: index, y: 0 }))
      const edgeWith = drawn({ points })
      const line = edgeLine(edgeWith, shapes)!
      expect(addBendPoint(edgeWith, line, { x: 200, y: 10 }) !== undefined).toBe(accepted)
    })
  })

  describe('bend points', () => {
    it('adds a bend point into the nearest segment, on the grid', () => {
      const bent = drawn({ points: [{ x: 150, y: 100 }] })
      const line = edgeLine(bent, shapes)!
      // the line runs down to the bend point, then up to the target: a point near the second segment goes behind the bend point
      expect(addBendPoint(bent, line, { x: 330.126, y: 80 })!.points).toEqual([{ x: 150, y: 100 }, { x: 330, y: 80 }])
      expect(addBendPoint(bent, line, { x: 120, y: 60 })!.points).toEqual([{ x: 120, y: 60 }, { x: 150, y: 100 }])
    })

    it.each([
      [2.49, 0],
      [2.5, 5],
      [-2.5, 0],
      [-2.51, -5],
      [99_997.4, 99_995],
      [99_997.5, 100_000],
      [99_998, 100_000],
      [100_003, 100_000],
      [200_000, 100_000],
      [-99_997.5, -99_995],
      [-99_997.6, -100_000],
      [-100_003, -100_000],
    ])('snaps the new bend point at x %f to %f, and y alike', (value, expected) => {
      const plain = drawn()
      const added = addBendPoint(plain, edgeLine(plain, shapes)!, { x: value, y: value })!
      expect(added.points).toEqual([{ x: expected, y: expected }])
    })

    it('puts the segment by the place of the click, before snapping', () => {
      // the segment goes from (100, 50) to the border of the target; the point 2.4 below the first bend lies nearest to the first segment
      const bent = drawn({ points: [{ x: 150, y: 100 }, { x: 250, y: 100 }] })
      const line = edgeLine(bent, shapes)!
      const added = addBendPoint(bent, line, { x: 152.4, y: 61 })!
      expect(added.points.map((point) => point.x)).toEqual([150, 150, 250])
      expect(added.points[0]).toEqual({ x: 150, y: 60 })
    })

    it('keeps the other bend points where they are, also when they lie off the grid', () => {
      const bent = drawn({ points: [{ x: 12.34, y: 7 }] })
      const line = edgeLine(bent, shapes)!
      const added = addBendPoint(bent, line, { x: 300, y: 80 })!
      expect(added.points).toEqual([{ x: 12.34, y: 7 }, { x: 300, y: 80 }])
      expect(moveBendPoint(added, 1, { x: 301, y: 83 }).points[0]).toEqual({ x: 12.34, y: 7 })
    })

    it('does not add a point that would lie on its neighbour', () => {
      const bent = drawn({ points: [{ x: 150, y: 100 }] })
      const line = edgeLine(bent, shapes)!
      expect(addBendPoint(bent, line, { x: 151, y: 99 })).toBe(bent)
      // five points away it is a point of its own
      expect(addBendPoint(bent, line, { x: 156, y: 99 })!.points).toHaveLength(2)
    })

    it('accepts the 50th and refuses the 51st bend point', () => {
      const plain = drawn()
      let current: CanvasEdge = plain
      for (let index = 0; index < CANVAS_LIMITS.bendPoints; index += 1) {
        current = addBendPoint(current, edgeLine(current, shapes)!, { x: 200 + index * 10, y: 100 + index * 10 })!
        expect(current.points).toHaveLength(index + 1)
      }
      expect(addBendPoint(current, edgeLine(current, shapes)!, { x: 900, y: 900 })).toBeUndefined()
    })

    it('stores the three points of the loop of a connection to itself, snapped, with the new one', () => {
      const own = fromView(shape({ id: 's3', x: 3, y: 2, width: 101, height: 41 }))
      const loopEdge = drawn({ sourceShapeId: 's3', targetShapeId: 's3' })
      const bends = edgeBends(loopEdge, [own])
      expect(bends).toHaveLength(3)
      const line = edgeLine(loopEdge, [own])!
      const added = addBendPoint(loopEdge, line, { x: 200, y: -30 }, bends)!
      expect(added.points).toHaveLength(4)
      for (const point of added.points) {
        expect(Math.abs(point.x % 5)).toBe(0)
        expect(Math.abs(point.y % 5)).toBe(0)
      }
      // the last point removed gives the computed loop again
      let rest = added
      while (rest.points.length > 0) rest = removeBendPoint(rest, 0)
      expect(edgeBends(rest, [own])).toEqual(bends)
    })

    it('moves a bend point onto the grid and removes one', () => {
      const bent = drawn({ points: [{ x: 1, y: 1 }, { x: 2, y: 2 }], error: 'x' })
      expect(moveBendPoint(bent, 1, { x: 5.555, y: -3 })).toMatchObject({ points: [{ x: 1, y: 1 }, { x: 5, y: -5 }], error: undefined })
      expect(removeBendPoint(bent, 0).points).toEqual([{ x: 2, y: 2 }])
    })

    it.each([
      ['ArrowRight', false, { x: 150, y: 85 }, { x: 155, y: 85 }],
      ['ArrowRight', false, { x: 152, y: 85 }, { x: 155, y: 85 }],
      ['ArrowLeft', false, { x: 152, y: 85 }, { x: 150, y: 85 }],
      ['ArrowLeft', false, { x: 150, y: 85 }, { x: 145, y: 85 }],
      ['ArrowDown', false, { x: 150, y: 85 }, { x: 150, y: 90 }],
      ['ArrowUp', false, { x: 150, y: 85 }, { x: 150, y: 80 }],
      ['ArrowRight', true, { x: 150, y: 85 }, { x: 175, y: 85 }],
      ['ArrowRight', true, { x: 152, y: 85 }, { x: 175, y: 85 }],
      ['ArrowLeft', true, { x: 150, y: 85 }, { x: 125, y: 85 }],
      ['ArrowLeft', true, { x: 160, y: 85 }, { x: 150, y: 85 }],
      ['ArrowRight', false, { x: 99_995, y: 0 }, { x: 100_000, y: 0 }],
      ['ArrowDown', true, { x: 0, y: 99_980 }, { x: 0, y: 100_000 }],
      ['ArrowLeft', false, { x: -99_995, y: 0 }, { x: -100_000, y: 0 }],
    ] as const)('moves a bend point with %s (stronger: %s) from %j to %j', (key, major, from, to) => {
      const bent = drawn({ points: [{ x: 1, y: 1 }, from] })
      const moved = nudgeBendPoint(bent, 1, key, major)
      expect(moved.points).toEqual([{ x: 1, y: 1 }, to])
    })

    it.each([
      ['ArrowRight', { x: 100_000, y: 0 }],
      ['ArrowLeft', { x: -100_000, y: 0 }],
      ['ArrowDown', { x: 0, y: 100_000 }],
      ['ArrowUp', { x: 0, y: -100_000 }],
    ] as const)('does not move a bend point at the limit with %s', (key, at) => {
      const bent = drawn({ points: [at] })
      expect(nudgeBendPoint(bent, 0, key, false)).toBe(bent)
      expect(nudgeBendPoint(bent, 0, key, true)).toBe(bent)
    })

    it('finds the segment nearest to a point', () => {
      const line = [{ x: 0, y: 0 }, { x: 100, y: 0 }, { x: 100, y: 100 }]
      expect(insertionIndex(line, { x: 50, y: 5 })).toBe(0)
      expect(insertionIndex(line, { x: 95, y: 60 })).toBe(1)
    })
  })

  describe('geometry', () => {
    it('leaves a shape at its border towards the target', () => {
      expect(borderPoint(shapes[0]!, { x: 300, y: 20 })).toEqual({ x: 100, y: 20 })
      expect(borderPoint(shapes[0]!, { x: 50, y: 400 })).toEqual({ x: 50 + 0, y: 40 })
      expect(borderPoint(shapes[0]!, { x: 50, y: 20 })).toEqual({ x: 50, y: 20 })
    })

    it('draws the line from the border of the source through the bend points to the border of the target', () => {
      const line = edgeLine(drawn({ points: [{ x: 200, y: 100 }] }), shapes)!
      expect(line).toHaveLength(3)
      expect(line[1]).toEqual({ x: 200, y: 100 })
      expect(line[0]!.x).toBeGreaterThan(0)
      expect(line[2]!.x).toBeLessThan(400)
    })

    it('draws a connection of a shape to itself as a loop and skips an edge of a shape that is not there', () => {
      expect(edgeLine(drawn({ targetShapeId: 's1' }), shapes)!.length).toBeGreaterThan(3)
      expect(edgeLine(drawn({ targetShapeId: 'gone' }), shapes)).toBeUndefined()
    })

    it('puts the label on the longest segment', () => {
      expect(labelPoint([{ x: 0, y: 0 }, { x: 10, y: 0 }, { x: 10, y: 100 }])).toEqual({ x: 10, y: 50 })
    })

    it('removes the edges of a removed shape only', () => {
      const other = drawn({ id: 'other', sourceShapeId: 's1', targetShapeId: 's1' })
      expect(withoutShapeEdges([drawn(), other], 's2').map((entry) => entry.id)).toEqual(['other'])
    })
  })

  describe('names and the details panel', () => {
    it('shows the name of a connection, and "Source → Target" for a new one', () => {
      expect(edgeLabel(drawn(), shapes)).toBe('SAP ERP → Salesforce')
      const created = newEdge('s1', 's2', { metatypeId: METATYPE_FLOW, newKey: 'k' })
      expect(edgeLabel(created, shapes)).toBe('SAP ERP → Salesforce')
      expect(edgeLabel(drawn({ name: 'Orders' }), shapes)).toBe('Orders')
    })

    it('hands the connection to the panel as its entity', () => {
      expect(edgeSubject(drawn(), shapes)).toMatchObject({ entityId: 21, metatypeId: METATYPE_FLOW })
      const created = newEdge('s1', 's2', { metatypeId: METATYPE_FLOW, newKey: 'k' })
      expect(edgeSubject(created, shapes)).toMatchObject({ entityId: undefined, newEntity: { key: 'k' } })
    })

    it('enters the description and values of a new connection', () => {
      let created = newEdge('s1', 's2', { metatypeId: METATYPE_FLOW, newKey: 'k' })
      created = applyNewConnectionEdit(created, { field: 'description', value: 'Orders' })
      created = applyNewConnectionEdit(created, { field: 'property', propertyDefId: 'p', value: 'REST' })
      expect(created.newConnection).toMatchObject({ description: 'Orders', properties: { p: 'REST' } })
      expect(applyNewConnectionEdit(created, { field: 'property', propertyDefId: 'p', value: undefined }).newConnection?.properties).toEqual({})
      expect(applyNewConnectionEdit(drawn(), { field: 'description', value: 'x' })).toEqual(drawn())
    })
  })

  describe('the save', () => {
    const named: CanvasShape[] = shapes
    it('writes the edges with their bend points and the new connections once', () => {
      const created = newEdge('s1', 's2', { metatypeId: METATYPE_FLOW, newKey: 'k1' })
      const request = writeRequest(named, {}, [{ ...drawn({ points: [{ x: 1.5, y: 2 }] }), id: 'e1' }, created])
      expect(request.edges).toEqual([
        { id: 'e1', connectionId: 21, sourceShapeId: 's1', targetShapeId: 's2', points: [{ x: 1.5, y: 2 }] },
        { id: created.id, newConnectionKey: 'k1', sourceShapeId: 's1', targetShapeId: 's2', points: [] },
      ])
      expect(request.newConnections).toEqual([{ key: 'k1', metatypeId: METATYPE_FLOW }])
    })

    it('writes the description and values of a new connection, leaving out empty ones', () => {
      let created = newEdge('s1', 's2', { metatypeId: METATYPE_FLOW, newKey: 'k1' })
      created = applyNewConnectionEdit(applyNewConnectionEdit(created, { field: 'description', value: 'Orders' }), { field: 'property', propertyDefId: 'p', value: 'REST' })
      created = applyNewConnectionEdit(created, { field: 'property', propertyDefId: 'q', value: '' })
      expect(writeRequest(named, {}, [created]).newConnections).toEqual([
        { key: 'k1', metatypeId: METATYPE_FLOW, description: 'Orders', properties: [{ propertyDefId: 'p', value: 'REST' }] },
      ])
    })

    it('leaves out an edge of a shape that is not saved, and with it the new connection', () => {
      const unnamed: CanvasShape = { ...fromView(shape({ id: 's3' })), entityId: undefined, newEntity: { key: 'n', metatypeId: METATYPE_COMPONENT }, name: '', editing: true }
      const created = newEdge('s1', 's3', { metatypeId: METATYPE_FLOW, newKey: 'k1' })
      const request = writeRequest([...named, unnamed], {}, [created])
      expect(request.edges).toEqual([])
      expect(request.newConnections).toEqual([])
    })

    it('writes the change of a connection that an edge shows, and not that of one no edge shows', () => {
      const edits = applyEdit(applyEdit({}, 21, 2, { field: 'description', value: 'Changed' }), 99, 1, { field: 'description', value: 'x' })
      expect(writeRequest(named, edits, [drawn()]).entityUpdates).toEqual([{ entityId: 21, expectedVersion: 2, description: 'Changed' }])
      expect(writeRequest(named, edits, []).entityUpdates).toBeUndefined()
    })

    it('has unsaved changes for a new, moved or removed edge and a changed connection', () => {
      const saved = [drawn()]
      expect(hasUnsavedChanges(named, named, {}, saved, saved)).toBe(false)
      expect(hasUnsavedChanges(named, named, {}, [], saved)).toBe(true)
      expect(hasUnsavedChanges(named, named, {}, [...saved, newEdge('s1', 's2', { metatypeId: METATYPE_FLOW, newKey: 'k' })], saved)).toBe(true)
      expect(hasUnsavedChanges(named, named, {}, [drawn({ points: [{ x: 1, y: 1 }] })], saved)).toBe(true)
      expect(hasUnsavedChanges(named, named, applyEdit({}, 21, 2, { field: 'description', value: 'x' }), saved, saved)).toBe(true)
      expect(isEdgeUnsaved(drawn(), saved)).toBe(false)
      expect(isEdgeUnsaved(drawn({ points: [{ x: 1, y: 1 }] }), saved)).toBe(true)
    })

    it('marks the edges that a 422 names: by position, by new connection and by change of the connection', () => {
      const created = newEdge('s1', 's2', { metatypeId: METATYPE_FLOW, newKey: 'k1' })
      const existing = drawn({ id: 'e1' })
      const request = writeRequest(named, applyEdit({}, 21, 2, { field: 'description', value: 'x' }), [existing, created])
      const marks = rejectedShapes(
        [
          { field: 'edges[0].sourceShapeId', message: 'wrong shape' },
          { field: 'newConnections[0]', message: 'endpoint not allowed' },
          { field: 'entityUpdates[0].properties[0]', message: 'value missing' },
        ],
        request,
        named,
        [existing, created],
      )
      expect(marks.edges.get('e1')).toBe('wrong shape')
      expect(marks.edges.get(created.id)).toBe('endpoint not allowed')
      expect(marks.fields.get('k1|')).toBe('endpoint not allowed')
    })
  })
})

// spec diagram/bpmn-data-objects "Data associations and their direction" (us-083-bpmn-data-objects D5): the types a drag offers
describe('connection types of a line drawn between data shapes and tasks', () => {
  const view = bpmnView([])
  const type = (id: string) => view.viewpoint.allowedRelations.find((entry) => entry.id === id)!
  const KEY = {
    object: 'bpmn:DataObject',
    store: 'bpmn:DataStore',
    task: 'bpmn:Task',
    gateway: 'bpmn:ExclusiveGateway',
    software: 'generic:Box',
  }
  const tasks: string[] = [BPMN_TYPES.task, BPMN_TYPES.userTask]

  /** The metamodel's answer for the pair, as the constraints of the package give it: data ends are open, the task ends are guarded. */
  function answer(source: string, target: string): AllowedConnectionResult {
    const options: AllowedConnectionResult['options'] = []
    const add = (id: string, direction: 'source-to-target' | 'target-to-source') => options.push({ connectionMetatype: type(id), direction })
    // "Data Input Association": any element to a task
    if (tasks.includes(target)) add(BPMN_TYPES.dataInput, 'source-to-target')
    else if (tasks.includes(source)) add(BPMN_TYPES.dataInput, 'target-to-source')
    // "Data Output Association": a task to any element
    if (tasks.includes(source)) add(BPMN_TYPES.dataOutput, 'source-to-target')
    else if (tasks.includes(target)) add(BPMN_TYPES.dataOutput, 'target-to-source')
    // "Realized By": any element to any element
    add(BPMN_TYPES.realizedBy, 'source-to-target')
    if (tasks.includes(source) && tasks.includes(target)) add(BPMN_TYPES.sequenceFlow, 'source-to-target')
    return { allowed: true, options }
  }

  const offered = (source: string, target: string, ends: { source?: string; target?: string }) =>
    connectionOptions(view, answer(source, target), ends).map((option) => `${option.name}${option.reversed ? ' (reversed)' : ''}`)

  it('offers the input association only, from a data object to a task', () => {
    expect(offered(BPMN_TYPES.dataObject, BPMN_TYPES.task, { source: KEY.object, target: KEY.task })).toEqual(['Data Input Association'])
  })

  it('offers the output association only, from a task to a data object, and not the input association reversed', () => {
    expect(offered(BPMN_TYPES.userTask, BPMN_TYPES.dataObject, { source: 'bpmn:UserTask', target: KEY.object })).toEqual(['Data Output Association'])
  })

  it.each([BPMN_TYPES.dataObject, BPMN_TYPES.dataStore])('offers the output association to the data shape %s', (target) => {
    expect(offered(BPMN_TYPES.task, target, { source: KEY.task, target: target === BPMN_TYPES.dataObject ? KEY.object : KEY.store })).toEqual(['Data Output Association'])
  })

  it('offers no data association and no "Realized By" from a gateway to a task', () => {
    expect(offered(BPMN_TYPES.gateway, BPMN_TYPES.task, { source: KEY.gateway, target: KEY.task })).toEqual([])
  })

  it('offers "Realized By" from a data store to another element, and the input association to a task', () => {
    expect(offered(BPMN_TYPES.dataStore, BPMN_TYPES.systemSoftware, { source: KEY.store, target: KEY.software })).toEqual(['Realized By'])
    expect(offered(BPMN_TYPES.dataStore, BPMN_TYPES.task, { source: KEY.store, target: KEY.task })).toEqual(['Data Input Association', 'Realized By'])
  })

  it('offers no "Realized By" from a data object, and none from a task to a data store', () => {
    expect(offered(BPMN_TYPES.dataObject, BPMN_TYPES.systemSoftware, { source: KEY.object, target: KEY.software })).toEqual([])
    expect(offered(BPMN_TYPES.task, BPMN_TYPES.dataStore, { source: KEY.task, target: KEY.store })).toEqual(['Data Output Association'])
  })

  it('offers a type without a rule as before, also reversed', () => {
    expect(offered(BPMN_TYPES.task, BPMN_TYPES.userTask, { source: KEY.task, target: 'bpmn:UserTask' })).toEqual(['Sequence Flow'])
    const reversed = connectionOptions(view, { allowed: true, options: [{ connectionMetatype: type(BPMN_TYPES.sequenceFlow), direction: 'target-to-source' }] }, { source: KEY.task, target: KEY.task })
    expect(reversed).toEqual([{ metatypeId: BPMN_TYPES.sequenceFlow, name: 'Sequence Flow', reversed: true }])
  })

  it('offers every type of the metamodel when no ends are given', () => {
    expect(connectionOptions(view, answer(BPMN_TYPES.gateway, BPMN_TYPES.task)).map((option) => option.name)).toEqual(['Data Input Association', 'Data Output Association', 'Realized By'])
  })

  it('leaves the data rules out of a diagram of another notation', () => {
    const other = bpmnView([], [], 'archimate3')
    expect(connectionOptions(other, answer(BPMN_TYPES.gateway, BPMN_TYPES.task), { source: KEY.gateway, target: KEY.task }).map((option) => option.name)).toEqual(['Data Input Association', 'Data Output Association', 'Realized By'])
  })

  it('leaves out of "Add connected element" the data associations that the source shape cannot start', () => {
    const results = new Map([
      [BPMN_TYPES.task, answer(BPMN_TYPES.dataStore, BPMN_TYPES.task)],
      [BPMN_TYPES.systemSoftware, answer(BPMN_TYPES.dataStore, BPMN_TYPES.systemSoftware)],
    ])
    const names = (sourceKey: string) => connectedOptions(view, results, sourceKey).map((option) => `${option.connection.name} -> ${option.target.name}`)
    expect(names(KEY.store)).toEqual(['Data Input Association -> Task', 'Realized By -> System Software', 'Realized By -> Task'])
    expect(names(KEY.object)).toEqual(['Data Input Association -> Task'])
    expect(names(KEY.task)).toEqual([])
  })
})
