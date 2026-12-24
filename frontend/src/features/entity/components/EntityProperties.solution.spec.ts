import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { dropDraft, hasDraft } from '../../../shared/editing/panelInputs'
import type { EntitySelection } from '../../../shared/state/selection'
import { knownPrincipal } from '../../../shared/state/principal'
import { session } from '../../../shared/state/session'
import { ME_DETAILS_ARCHITECT, SAP, TYPE_SYSTEM, sapDetails } from '../../../test/entityDetails'
import { MAPPINGS, PROPERTY_OWNER, PROPERTY_STATUS } from '../../../test/entityPanel'
import { testRouter } from '../../../test/router'
import EntityProperties from './EntityProperties.vue'

// spec platform/properties-editing "Edit in a solution" and "Changed by others meanwhile" (US-174 AC2, AC5; design D4, D5): the panel
// against a stateful solution whose delta another person can change

enableAutoUnmount(afterEach)
const SOLUTION = { id: 'c0000000-0000-4000-8000-000000000001', name: 'CRM Migration' }
const DELTA = 'd0000000-0000-4000-8000-000000000001'
const SUBJECT: EntitySelection = { kind: 'entity', entityId: SAP, name: 'SAP ERP', solution: SOLUTION }
const REPOSITORY: Record<string, string> = { [PROPERTY_OWNER]: 'Finance', [PROPERTY_STATUS]: 'Draft' }

interface Delta {
  version: number
  changes: Record<string, string>
}
interface Write {
  method: string
  version: string | null
  body: { properties?: { propertyDefId: string; value: string }[] }
}

function backend(start: { delta?: Delta; completed?: boolean } = {}) {
  const state = { delta: start.delta, completed: start.completed ?? false, writable: [PROPERTY_OWNER, PROPERTY_STATUS], mappingsFail: false }
  const writes: Write[] = []
  const respond = (status: number, body: unknown) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const typed = (id: string, value: string) => (id === PROPERTY_STATUS ? { valueEnum: value } : { valueText: value })
  const deltaBody = () => ({
    id: DELTA,
    solutionId: SOLUTION.id,
    deltaType: 'modified',
    version: state.delta!.version,
    entityId: SAP,
    name: 'SAP ERP',
    description: null,
    properties: [],
    changes: Object.entries(state.delta!.changes).map(([id, value]) => ({ field: 'property', propertyDefId: id, propertyName: id, dataType: id === PROPERTY_STATUS ? 'enum' : 'string', redacted: false, before: typed(id, REPOSITORY[id]!), after: typed(id, value), lastEditedBy: null })),
  })
  const details = () => {
    const values = { ...REPOSITORY, ...state.delta?.changes }
    return {
      ...sapDetails(),
      properties: Object.entries(values).map(([id, value]) => ({ propertyDefId: id, propertyName: id === PROPERTY_OWNER ? 'Owner' : 'Status', dataType: id === PROPERTY_STATUS ? 'enum' : 'string', redacted: false, ...typed(id, value) })),
      nameWritable: !state.completed && state.writable.length > 0,
      fields: MAPPINGS.map((mapping) => ({ propertyDefId: mapping.propertyDefinition.id, readable: true, writable: !state.completed && state.writable.includes(mapping.propertyDefinition.id) })),
      solution: { ...SOLUTION, completed: state.completed },
      lifecycle: state.delta ? 'modified' : 'active',
      changedBy: null,
      deltaId: null,
      ownDelta: state.delta ? { id: DELTA, version: state.delta.version, deltaType: 'modified' } : null,
    }
  }
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    const method = init?.method ?? 'GET'
    if (path === `/api/v1/solutions/${SOLUTION.id}/entity-details`) return respond(200, details())
    if (path === `/api/v1/metamodel/metatypes/${TYPE_SYSTEM.id}`) {
      return state.mappingsFail ? respond(500, { title: 'x', status: 500 }) : respond(200, { ...TYPE_SYSTEM, version: 1, isConnection: false, sortOrder: 0, scope: 'imported', propertyMappings: MAPPINGS, connectionConstraints: [] })
    }
    const deltas = `/api/v1/solutions/${SOLUTION.id}/deltas`
    if (method !== 'GET' && path.startsWith(deltas)) {
      const body = JSON.parse(String(init?.body)) as Write['body']
      const version = new Headers(init?.headers).get('If-Match')
      writes.push({ method, version, body })
      if (method === 'PUT' && (!state.delta || version !== `"${state.delta.version}"`)) return respond(412, { type: 'urn:oea:problem:stale-version', title: 'x', status: 412 })
      state.delta = { version: (state.delta?.version ?? 0) + 1, changes: Object.fromEntries((body.properties ?? []).map((entry) => [entry.propertyDefId, entry.value])) }
      return respond(method === 'POST' ? 201 : 200, deltaBody())
    }
    if (path === `${deltas}/${DELTA}` && state.delta) return respond(200, deltaBody())
    return respond(404, { title: 'x', status: 404 })
  }) as typeof fetch
  return { fetchFn, state, writes }
}

async function show(api: ReturnType<typeof backend>) {
  const router = testRouter()
  await router.push('/catalog')
  const wrapper = mount(EntityProperties, { props: { subject: SUBJECT, visible: true, fetchFn: api.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return wrapper
}
const owner = (wrapper: VueWrapper) => wrapper.get(`[data-field="${PROPERTY_OWNER}"] :is(input, textarea)`)
const typeOwner = async (wrapper: VueWrapper, value: string) => {
  await owner(wrapper).setValue(value)
  await flushPromises()
}
const save = async (wrapper: VueWrapper) => {
  await wrapper.get('[data-testid="properties-form"]').trigger('submit')
  await flushPromises()
}

beforeEach(() => {
  session.me = ME_DETAILS_ARCHITECT as never
  knownPrincipal.key = '11'
})
afterEach(() => {
  session.me = undefined
  knownPrincipal.key = undefined
  dropDraft()
})

describe('EntityProperties in a solution', () => {
  it('captures the first change and then edits the captured delta', async () => {
    const api = backend()
    const wrapper = await show(api)
    await typeOwner(wrapper, 'Sales')
    await save(wrapper)
    await typeOwner(wrapper, 'Legal')
    await save(wrapper)
    expect(api.writes.map((write) => [write.method, write.version])).toEqual([['POST', null], ['PUT', '"1"']])
    expect(api.state.delta!.changes).toEqual({ [PROPERTY_OWNER]: 'Legal' })
  })

  it('keeps a change the solution already holds', async () => {
    const api = backend({ delta: { version: 3, changes: { [PROPERTY_STATUS]: 'Live' } } })
    const wrapper = await show(api)
    await typeOwner(wrapper, 'Sales')
    await save(wrapper)
    expect(api.state.delta!.changes).toEqual({ [PROPERTY_STATUS]: 'Live', [PROPERTY_OWNER]: 'Sales' })
  })

  it('stores nothing when another person changed the same value and the panel does not know it; the next save stores the own value', async () => {
    const api = backend({ delta: { version: 3, changes: { [PROPERTY_STATUS]: 'Live' } } })
    const wrapper = await show(api)
    await typeOwner(wrapper, 'Sales')
    api.state.delta = { version: 4, changes: { [PROPERTY_STATUS]: 'Live', [PROPERTY_OWNER]: 'Legal' } }
    await save(wrapper)
    expect(api.writes).toHaveLength(0)
    expect(wrapper.get(`[data-testid="edit-notice-${PROPERTY_OWNER}"]`).text()).toContain('Legal')
    expect((owner(wrapper).element as HTMLInputElement).value).toBe('Sales')
    await save(wrapper)
    expect(api.state.delta!.changes[PROPERTY_OWNER]).toBe('Sales')
  })

  it('stores at once when another person changed another value meanwhile, and keeps that value', async () => {
    const api = backend({ delta: { version: 3, changes: {} } })
    const wrapper = await show(api)
    await typeOwner(wrapper, 'Sales')
    api.state.delta = { version: 4, changes: { [PROPERTY_STATUS]: 'Live' } }
    await save(wrapper)
    expect(api.state.delta!.changes).toEqual({ [PROPERTY_STATUS]: 'Live', [PROPERTY_OWNER]: 'Sales' })
  })

  it('captures the change anew when another person removed the delta meanwhile', async () => {
    const api = backend({ delta: { version: 3, changes: {} } })
    const wrapper = await show(api)
    await typeOwner(wrapper, 'Sales')
    api.state.delta = undefined
    await save(wrapper)
    expect(api.writes.map((write) => write.method)).toEqual(['POST'])
    expect(hasDraft()).toBe(false)
  })

  it('has no inputs in a completed solution and says why', async () => {
    const wrapper = await show(backend({ completed: true }))
    expect(wrapper.find('[data-testid="properties-form"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="properties-read-only-reason"]').exists()).toBe(true)
  })

  it('keeps an input as unsaved that the person may not change any more when the rest is stored', async () => {
    const api = backend({ delta: { version: 3, changes: {} } })
    const wrapper = await show(api)
    await typeOwner(wrapper, 'Sales')
    api.state.writable = [PROPERTY_STATUS]
    api.state.delta = { version: 4, changes: {} }
    await wrapper.get('[data-testid="properties-description-input"]').setValue('New text')
    await save(wrapper)
    expect(api.state.delta!.changes).toEqual({})
    expect((owner(wrapper).element as HTMLInputElement).value).toBe('Sales')
    expect(wrapper.find('[data-testid="properties-lost-writable"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="properties-buttons"]').exists()).toBe(true)
  })

  it('shows the values as text when the metatype cannot be read', async () => {
    const api = backend()
    api.state.mappingsFail = true
    const wrapper = await show(api)
    expect(wrapper.get('[data-testid="properties-value-Owner"]').text()).toBe('Finance')
  })
})

describe('EntityProperties after a save', () => {
  it('says that it is saved and keeps the focus in the panel when the buttons go', async () => {
    const wrapper = await show(backend())
    await typeOwner(wrapper, 'Sales')
    ;(wrapper.get('[data-testid="properties-save"]').element as HTMLElement).focus()
    await save(wrapper)
    await flushPromises()
    expect(wrapper.find('[data-testid="properties-buttons"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="properties-announcement"]').text()).toBe('Saved.')
    expect(document.activeElement).toBe(wrapper.element)
  })
})
