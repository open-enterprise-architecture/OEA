import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { IDBFactory } from 'fake-indexeddb'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { dropDraft } from '../../../shared/editing/panelInputs'
import type { EntitySelection } from '../../../shared/state/selection'
import { knownPrincipal } from '../../../shared/state/principal'
import { session } from '../../../shared/state/session'
import { ME_DETAILS_ARCHITECT, SAP, TYPE_SYSTEM, sapDetails } from '../../../test/entityDetails'
import { MAPPINGS, PROPERTY_OWNER, PROPERTY_STATUS, panelBackend } from '../../../test/entityPanel'
import { testRouter } from '../../../test/router'
import { currentOffline, resetSolutionOffline } from '../../solution/offline/host'
import { createSolutionStore, useSolutionStore } from '../../solution/offline/solutionStore'
import EntityProperties from './EntityProperties.vue'

// spec solution/solution-offline "Saving without connection" in the properties panel (US-169 AC1; owner decision 2026-12-25: dialogs and
// the panel; design D1, D2): the panel keeps its change in a solution when no answer arrives

enableAutoUnmount(afterEach)
const SOLUTION = { id: 'c0000000-0000-4000-8000-000000000001', name: 'CRM Migration' }
const SUBJECT: EntitySelection = { kind: 'entity', entityId: SAP, name: 'SAP ERP', solution: SOLUTION }
const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(1))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')

const WRITER = { ...ME_DETAILS_ARCHITECT, permissions: [...ME_DETAILS_ARCHITECT.permissions, { permission: 'solution:write', grantedBy: [] }] }

type Answer = 'up' | 'down' | { status: number; problem?: string }
let answer: Answer
let writes: { method: string; body: unknown }[]

const respond = (status: number, body: unknown, type = status >= 400 ? 'application/problem+json' : 'application/json') =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': type } })

function fetchFn(): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    const method = init?.method ?? 'GET'
    if (path.endsWith('/me/offline-key')) return respond(200, { keyId: 'aaaaaaaaaaaaaaaa', key: KEY })
    if (answer === 'down') throw new TypeError('network')
    if (method !== 'GET') {
      writes.push({ method, body: JSON.parse(String(init?.body)) })
      if (typeof answer === 'object') return respond(answer.status, answer.problem ? { type: `urn:oea:problem:${answer.problem}`, status: answer.status } : {}, answer.problem ? undefined : 'text/html')
      return respond(201, {})
    }
    // the merge starts with the solution: here it has not come through yet
    if (path === `/api/v1/solutions/${SOLUTION.id}`) throw new TypeError('network')
    if (path === `/api/v1/solutions/${SOLUTION.id}/entity-details`) {
      return respond(200, {
        ...sapDetails(),
        properties: [
          { propertyDefId: PROPERTY_OWNER, propertyName: 'Owner', dataType: 'string', redacted: false, valueText: 'Finance' },
          { propertyDefId: PROPERTY_STATUS, propertyName: 'Status', dataType: 'enum', redacted: false, valueEnum: 'Draft' },
        ],
        nameWritable: true,
        fields: MAPPINGS.map((mapping) => ({ propertyDefId: mapping.propertyDefinition.id, readable: true, writable: true })),
        solution: { ...SOLUTION, completed: false },
        lifecycle: 'active',
        changedBy: null,
        deltaId: null,
        ownDelta: null,
      })
    }
    if (path === `/api/v1/metamodel/metatypes/${TYPE_SYSTEM.id}`) return respond(200, { ...TYPE_SYSTEM, version: 1, isConnection: false, sortOrder: 0, scope: 'imported', propertyMappings: MAPPINGS, connectionConstraints: [] })
    return respond(404, { title: 'x', status: 404 })
  }) as typeof fetch
}

beforeEach(() => {
  answer = 'up'
  writes = []
  session.me = WRITER as never
  knownPrincipal.key = '11'
  useSolutionStore(createSolutionStore({ idb: new IDBFactory() }))
  vi.stubGlobal('fetch', fetchFn())
})
afterEach(() => {
  resetSolutionOffline()
  useSolutionStore(undefined)
  session.me = undefined
  knownPrincipal.key = undefined
  dropDraft()
  vi.unstubAllGlobals()
})

async function show() {
  // the main window has started the kept changes of the person before any panel is open
  currentOffline()
  const router = testRouter()
  await router.push('/catalog')
  const wrapper = mount(EntityProperties, { props: { subject: SUBJECT, visible: true, fetchFn: fetchFn() }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  await currentOffline()?.start()
  return wrapper
}
const owner = (wrapper: VueWrapper) => wrapper.get(`[data-field="${PROPERTY_OWNER}"] :is(input, textarea)`)
async function saveOwner(wrapper: VueWrapper, value: string) {
  await owner(wrapper).setValue(value)
  await flushPromises()
  await wrapper.get('[data-testid="properties-form"]').trigger('submit')
  await new Promise((resolve) => setTimeout(resolve, 150))
  await flushPromises()
}
const kept = () => currentOffline()?.changesOf(SOLUTION.id) ?? []

describe('EntityProperties in a solution without a connection', () => {
  it('keeps the change with the values read as its base, and marks the panel as not transferred', async () => {
    const wrapper = await show()
    answer = 'down'
    await saveOwner(wrapper, 'Sales')
    expect(kept()).toHaveLength(1)
    expect(kept()[0]).toMatchObject({ action: 'modify', entityId: SAP, own: { [PROPERTY_OWNER]: 'Sales' }, base: { [PROPERTY_OWNER]: 'Finance' }, state: 'kept' })
    expect(wrapper.find('[data-testid="properties-not-transferred"]').exists()).toBe(true)
  })

  it.each([
    [{ status: 502 }, true],
    [{ status: 504 }, true],
    [{ status: 401, problem: 'unauthorized' }, true],
    [{ status: 422, problem: 'validation-failed' }, false],
    [{ status: 403, problem: 'forbidden' }, false],
    [{ status: 503, problem: 'query-timeout' }, false],
  ])('keeps a save answered with %j: %s', async (response, expectKept) => {
    const wrapper = await show()
    answer = response
    await saveOwner(wrapper, 'Sales')
    expect(kept().length).toBe(expectKept ? 1 : 0)
    expect(wrapper.find('[data-testid="properties-not-transferred"]').exists()).toBe(expectKept)
  })

  it('does not keep a change for a person without solution:write', async () => {
    session.me = ME_DETAILS_ARCHITECT as never
    const wrapper = await show()
    answer = 'down'
    await saveOwner(wrapper, 'Sales')
    expect(kept()).toHaveLength(0)
    expect(wrapper.find('[data-testid="properties-not-transferred"]').exists()).toBe(false)
  })

  it('shows the kept value on the next opening, from the cache of reads', async () => {
    const first = await show()
    answer = 'down'
    await saveOwner(first, 'Sales')
    first.unmount()
    const again = await show()
        await vi.waitFor(() => expect(again.find(`[data-field="${PROPERTY_OWNER}"] :is(input, textarea)`).exists()).toBe(true))
    expect((owner(again).element as HTMLInputElement).value).toBe('Sales')
    expect(again.find('[data-testid="properties-not-transferred"]').exists()).toBe(true)
  })

  it('adds a save with the connection back to the kept change instead of sending it past the merge', async () => {
    const wrapper = await show()
    answer = 'down'
    await saveOwner(wrapper, 'Sales')
    answer = 'up'
    await saveOwner(wrapper, 'Marketing')
    expect(writes).toEqual([])
    expect(kept()).toMatchObject([{ own: { [PROPERTY_OWNER]: 'Marketing' }, base: { [PROPERTY_OWNER]: 'Finance' }, revision: 2 }])
  })

  it('keeps nothing for the repository: a save without an answer shows the failure and keeps the input', async () => {
    const backend = panelBackend()
    const failing = (async (input: RequestInfo | URL, init?: RequestInit) => {
      if ((init?.method ?? 'GET') === 'PATCH') throw new TypeError('network')
      return backend.fetchFn(input, init)
    }) as typeof fetch
    currentOffline()
    const router = testRouter()
    await router.push('/catalog')
    const wrapper = mount(EntityProperties, { props: { subject: { kind: 'entity', entityId: SAP, name: 'SAP ERP' }, visible: true, fetchFn: failing }, global: { plugins: [ui, router] }, attachTo: document.body })
    await flushPromises()
    await saveOwner(wrapper, 'Sales')
    expect(kept()).toHaveLength(0)
    expect(wrapper.find('[data-testid="properties-not-transferred"]').exists()).toBe(false)
    expect((owner(wrapper).element as HTMLInputElement).value).toBe('Sales')
  })
})
