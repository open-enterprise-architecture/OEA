import { shallowRef } from 'vue'
import { PROPERTIES_HOST } from '../shared/layout/propertiesHost'
import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { IDBFactory } from 'fake-indexeddb'
import type { Router } from 'vue-router'
import { session } from '../shared/state/session'
import { diagramApi, diagramView, edge, ME_DIAGRAM_WRITER, shape, type DiagramApi } from './diagrams'
import { editingSession } from './collaboration'
import { testRouter } from './router'
import { setPendingDeletions } from '../shared/state/pendingDeletion'
import { createOfflineStore, type LocksLike, type OfflineStore } from '../features/diagram/offline/offlineStore'
import { useOfflineStore } from '../features/diagram/offline/offlineStore'
import DiagramCanvas from '../features/diagram/components/DiagramCanvas.vue'

// The harness of the specs of editing without a connection (US-164): a canvas with a session whose connection the spec drops and restores, an
// IndexedDB of its own, and a server that serves the offline key and the view.

export const SHAPE = 'd1000000-0000-4000-8000-000000000001'
export const OTHER = 'd1000000-0000-4000-8000-000000000002'
export const KEY_ID = 'aaaaaaaaaaaaaaaa'

export function keyBytes(seed = 1): string {
  return btoa(String.fromCharCode(...new Uint8Array(32).fill(seed))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

export function fakeLocks(held: Set<string>): LocksLike {
  return {
    request: (async (name: string, second: unknown, third?: (lock: object | null) => unknown) => {
      if (typeof second === 'function') {
        held.add(name)
        return new Promise(() => undefined)
      }
      return (third as (lock: object | null) => unknown)(held.has(name) ? null : {})
    }) as LocksLike['request'],
  }
}

export interface Server {
  /** the `operationSeq` the view read answers with */
  operationSeq: number
  /** requests to this path part fail like a lost network */
  down: string[]
  /** the requests seen, as `METHOD path` */
  seen: string[]
  keyStatus: number
}

export function harness() {
  const idb = new IDBFactory()
  const held = new Set<string>()
  const store: OfflineStore = createOfflineStore({ idb, locks: fakeLocks(held), storage: { getItem: () => 'tab-test', setItem: () => undefined } })
  useOfflineStore(store)
  session.me = ME_DIAGRAM_WRITER as unknown as typeof session.me
  session.loaded = true
  const server: Server = { operationSeq: 0, down: [], seen: [], keyStatus: 200 }
  return { idb, held, store, server }
}

export function reset() {
  useOfflineStore(undefined)
  session.me = undefined
  session.loaded = false
  setPendingDeletions([])
}

const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })

/** The fake diagram API with the offline key, the history of entities and the failing paths of the server. */
export function serverFor(api: DiagramApi, server: Server): DiagramApi {
  const wrapped = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    server.seen.push(`${(init?.method ?? 'GET').toUpperCase()} ${url.pathname}${url.search}`)
    if (server.down.some((part) => url.pathname.includes(part))) throw new TypeError('network')
    if (url.pathname === '/api/v1/me/offline-key') {
      if (server.keyStatus !== 200) return json(server.keyStatus, { type: 'urn:oea:problem:x', status: server.keyStatus })
      return json(200, { keyId: url.searchParams.get('keyId') ?? KEY_ID, key: keyBytes() })
    }
    const history = /^\/api\/v1\/entities\/(\d+)\/history$/.exec(url.pathname)
    if (history) return json(200, { entityId: Number(history[1]), entityName: 'Legacy CRM', openIssues: [], currentVersion: 4, created: {}, actors: [], versions: [], page: {}, nextCursor: null })
    const version = /^\/api\/v1\/entities\/(\d+)\/versions\/(\d+)$/.exec(url.pathname)
    if (version) {
      return json(200, {
        entityId: Number(version[1]),
        entityName: 'Legacy CRM',
        version: Number(version[2]),
        changedAt: '2026-12-18T10:00:00Z',
        changedBy: { id: 1, name: 'Kurt' },
        fields: [
          { field: 'name', label: 'Name', isSystemField: true, dataType: 'string', value: 'Legacy CRM', restricted: false },
          { field: 'description', label: 'Description', isSystemField: true, dataType: 'string', value: 'The old system', restricted: false },
          { field: 'e1000000-0000-4000-8000-000000000001', label: 'Status', isSystemField: false, dataType: 'string', value: 'Retired', restricted: false },
        ],
      })
    }
    const response = await api(input, init)
    if (server.operationSeq > 0 && /^\/api\/v1\/views\/diagrams\/[^/]+$/.test(url.pathname) && (init?.method ?? 'GET') === 'GET') {
      const body = await response.json()
      return json(200, { ...body, operationSeq: server.operationSeq })
    }
    return response
  }) as DiagramApi
  wrapped.state = api.state
  return wrapped
}

export interface Mounted {
  wrapper: VueWrapper
  presence: ReturnType<typeof editingSession>
  api: DiagramApi
  router: Router
}

const mounted: VueWrapper[] = []

export async function mountOffline(server: Server, options: { shapes?: ReturnType<typeof shape>[]; edges?: ReturnType<typeof edge>[]; editable?: boolean; canDelete?: boolean; notes?: import('../features/diagram/api/diagramView').DiagramNote[]; presence?: ReturnType<typeof editingSession>; me?: unknown; entities?: unknown; host?: HTMLElement } = {}): Promise<Mounted> {
  const shapes = options.shapes ?? [shape()]
  const api = serverFor(diagramApi({ relaxed: true, me: (options.me ?? ME_DIAGRAM_WRITER) as never, shapes, edges: options.edges ?? [], ...(options.notes ? { notes: options.notes } : {}), ...(options.entities ? { entities: options.entities as never } : {}) }), server)
  const view = { ...diagramView(shapes, {}, options.edges ?? []), notes: options.notes ?? [] }
  const presence = options.presence ?? editingSession()
  const router = testRouter()
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable: options.editable ?? true, canDelete: options.canDelete ?? false, fetchFn: api, presence, panelsInProperties: options.host !== undefined },
    global: { plugins: [ui, router], provide: options.host ? { [PROPERTIES_HOST as symbol]: shallowRef(options.host) } : {} },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await settle(60)
  return { wrapper, presence, api, router }
}

export function unmountAll() {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
}

/** Lets promises and the short timers of the canvas run. */
export async function settle(ms = 0) {
  await flushPromises()
  if (ms > 0) await new Promise((resolve) => setTimeout(resolve, ms))
  await flushPromises()
}

type Presence = ReturnType<typeof editingSession>

/** The connection is lost while the person could edit and the end was not a withdrawal. */
export async function loseConnection(presence: Presence, status: 'reconnecting' | 'session-ended' | 'unavailable' = 'reconnecting') {
  presence.state.canEdit = false
  presence.state.offlineEditing = true
  presence.state.status = status
  await settle()
}

/** The connection returns: a `welcome` that finds the diagram at `operationSeq`. */
export async function reconnect(presence: Presence, options: { canEdit?: boolean; operationSeq?: number } = {}) {
  presence.state.status = 'live'
  presence.state.canEdit = options.canEdit ?? true
  presence.state.offlineEditing = false
  presence.state.operationSeq = options.operationSeq ?? presence.state.operationSeq
  presence.handlers.resync?.()
  await settle(20)
}

export async function selectShape(wrapper: VueWrapper, id: string) {
  wrapper.get(`[data-testid="shape-${id}"]`).element.closest('.vue-flow__node')!.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
  await flushPromises()
}

export async function press(wrapper: VueWrapper, key: string) {
  await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key })
}

/** One own gesture: the selected shape moves by one step to the right. */
export async function move(wrapper: VueWrapper, id = SHAPE) {
  await selectShape(wrapper, id)
  await press(wrapper, 'ArrowRight')
  await settle()
}

export { ME_DIAGRAM_WRITER }

/** The place and size of a shape in pt as Vue Flow was given it. */
export function placeOf(wrapper: VueWrapper, id: string) {
  const element = wrapper.get<HTMLElement>(`.vue-flow__node[data-id="${id}"]`).element
  const match = /translate\(([-\d.]+)px, ([-\d.]+)px\)/.exec(element.style.transform)!
  return { x: Math.round(Number(match[1]) * 0.75 * 100) / 100, y: Math.round(Number(match[2]) * 0.75 * 100) / 100 }
}

/** A page of another tab of the same browser: the same IndexedDB and locks, a tab ID of its own. */
export function asTab(h: ReturnType<typeof harness>, tabId: string): OfflineStore {
  const store = createOfflineStore({ idb: h.idb, locks: fakeLocks(h.held), storage: { getItem: () => tabId, setItem: () => undefined } })
  useOfflineStore(store)
  return store
}
