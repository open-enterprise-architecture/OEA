/** Test and story data for the diagrams of the portal (SCR-052, US-187): a process with a responsible person, a note and an edge with two n-connections. */
import type { DiagramNote, DiagramView } from '../features/diagram/api/diagramView'
import type { PortalDiagramSummary } from '../features/portal/api/portal'
import { assignment, BPMN_TYPES, bpmnEdge, bpmnShape, bpmnView, withAssignments } from './bpmn'
import { entityViewApi, sapDetails, TYPE_SYSTEM } from './entityDetails'
import { METATYPE_CARRIES, PROP_TRANSFORMATION } from './diagrams'
import { ME_PORTAL_READER } from './portal'

export const PROCESS_ID = 'e5000000-0000-4000-8000-000000000001'
export const TASK_SHAPE = 'd5000000-0000-4000-8000-000000000003'
export const STORE_EDGE = 'f5000000-0000-4000-8000-000000000002'

const actor = { type: 'person', id: 7, displayName: 'Anna' } as unknown as DiagramNote['createdBy']
export const PROCESS_NOTE: DiagramNote = {
  id: 'a5000000-0000-4000-8000-000000000001',
  text: 'The limit changes in **March**.',
  color: 'yellow',
  hiddenInExport: false,
  x: 420,
  y: 190,
  width: 150,
  height: 50,
  z: 0,
  linkedShapeIds: [TASK_SHAPE],
  createdBy: actor,
  createdAt: '2026-12-18T10:00:00Z',
  updatedBy: actor,
  updatedAt: '2026-12-18T10:00:00Z',
}

const TASK_TYPE = { id: BPMN_TYPES.userTask, name: 'User Task', abbreviation: 'UT' }
const START = 'd5000000-0000-4000-8000-000000000002'
const END = 'd5000000-0000-4000-8000-000000000004'
const POOL = 'd5000000-0000-4000-8000-000000000001'
const STORE = 'd5000000-0000-4000-8000-000000000005'
const base = bpmnView(
  [
    bpmnShape(POOL, 'Order Handling', 'pool', 20, 20, 600, 290),
    bpmnShape(START, 'Order received', 'startEvent', 80, 60, 27, 27, POOL),
    withAssignments(bpmnShape(TASK_SHAPE, 'Check order', 'userTask', 220, 45, 110, 60, POOL), { persons: [assignment('Anna Keller', 701)] }),
    bpmnShape(END, 'Order accepted', 'endEvent', 460, 60, 27, 27, POOL),
    bpmnShape(STORE, 'Orders', 'dataStore', 250, 220, 50, 50, POOL),
  ],
  [
    bpmnEdge('f5000000-0000-4000-8000-000000000001', 'sequenceFlow', START, TASK_SHAPE, 'Received'),
    { ...bpmnEdge(STORE_EDGE, 'dataOutput', TASK_SHAPE, STORE, 'Stores'), nConnectionCount: 2, nConnections: [{ metatypeId: METATYPE_CARRIES, metatypeName: 'Carries Data', count: 2 }] },
    bpmnEdge('f5000000-0000-4000-8000-000000000003', 'sequenceFlow', TASK_SHAPE, END, 'Accepted'),
  ],
)

/** The diagram "Order Process" as the portal answers it while the notes are not released. */
export const PROCESS_VIEW: DiagramView = { ...base, diagram: { ...base.diagram, id: PROCESS_ID, name: 'Order Process', description: 'From the order to its acceptance' } }
const entityOf = (shapeId: string) => PROCESS_VIEW.shapes.find((shape) => shape.id === shapeId)!.entity.id
export const TASK_ENTITY = entityOf(TASK_SHAPE)
export const STORE_CONNECTION = PROCESS_VIEW.edges.find((edge) => edge.id === STORE_EDGE)!.connection.id
export const withNotes = (view: DiagramView): DiagramView => ({ ...view, notes: [PROCESS_NOTE] })

export const PROCESS_SUMMARY: PortalDiagramSummary = { id: PROCESS_ID, name: 'Order Process', description: 'From the order to its acceptance', viewpointName: PROCESS_VIEW.viewpoint.name }

/** `count` diagrams "Diagram 001" and so on, for the pages of 50. */
export const manyDiagrams = (count: number): PortalDiagramSummary[] =>
  Array.from({ length: count }, (_, index) => ({ id: `e6000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`, name: `Diagram ${String(index + 1).padStart(3, '0')}`, description: null, viewpointName: 'Landscape' }))

export interface PortalDiagramApiOptions {
  me?: unknown
  /** the answer for the diagram, read on every request; `undefined` answers 404 */
  view?: () => DiagramView | undefined
  failing?: boolean
  recorded?: string[]
}

/** A fake of what the page of a diagram reads: the view, the n-connections of its edge, and the details of the entity and the connection. */
export function portalDiagramApi(options: PortalDiagramApiOptions = {}): typeof fetch {
  const inner = entityViewApi({ me: options.me ?? ME_PORTAL_READER })
  const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const problem = (status: number) => json({ type: 'urn:oea:problem:not-found', title: 'x', status }, status)
  return async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    options.recorded?.push(url.pathname + url.search)
    if (url.pathname === `/api/v1/portal/diagrams/${PROCESS_ID}`) {
      if (options.failing) return problem(500)
      const view = options.view ? options.view() : PROCESS_VIEW
      return view ? json(view) : problem(404)
    }
    if (url.pathname.startsWith('/api/v1/portal/diagrams/')) return problem(404)
    if (url.pathname === `/api/v1/portal/entities/${STORE_CONNECTION}/connections`) {
      const entry = (id: number, otherId: number, name: string) => ({
        id,
        name: `Carries ${name}`,
        version: 1,
        metatype: { id: METATYPE_CARRIES, name: 'Carries Data', abbreviation: 'CD', isConnection: true },
        lifecycle: 'active',
        otherEnd: { id: otherId, name, metatype: TYPE_SYSTEM, connection: false, lifecycle: 'active' },
      })
      return json({ items: [entry(811, 821, 'Customer'), entry(812, 822, 'Order Line')], page: { page: 0, pageSize: 50, totalElements: 2, totalPages: 1 }, nextCursor: null })
    }
    const entity = /^\/api\/v1\/portal\/entities\/(\d+)$/.exec(url.pathname)
    if (entity && Number(entity[1]) === STORE_CONNECTION) {
      return json(
        sapDetails({
          id: STORE_CONNECTION,
          name: 'Stores',
          connection: true,
          description: undefined,
          metatype: { id: BPMN_TYPES.dataOutput, name: 'Data Output Association', abbreviation: 'DOA' },
          source: { id: TASK_ENTITY, name: 'Check order', metatype: TASK_TYPE },
          target: { id: entityOf(STORE), name: 'Orders', metatype: { id: BPMN_TYPES.dataStore, name: 'BPMN Data Store', abbreviation: 'BDS' } },
          properties: [{ propertyDefId: PROP_TRANSFORMATION, propertyName: 'Transformation type', dataType: 'enum', redacted: false, valueEnum: 'create' }],
        }),
      )
    }
    if (entity) {
      return json(
        sapDetails({ id: Number(entity[1]), name: 'Check order', description: 'Checks the limit of the customer', metatype: TASK_TYPE }),
      )
    }
    return inner(input, init)
  }
}
