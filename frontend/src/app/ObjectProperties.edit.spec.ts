import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { dropDraft, hasDraft } from '../shared/editing/panelInputs'
import { onObjectSaved, type ObjectSaved } from '../shared/editing/objectSaved'
import { navigation } from '../shared/state/navigation'
import { knownPrincipal } from '../shared/state/principal'
import { session } from '../shared/state/session'
import { CATALOG } from '../test/catalogs'
import { diagramView } from '../test/diagrams'
import { ME_DETAILS_ARCHITECT } from '../test/entityDetails'
import { testRouter } from '../test/router'
import ObjectProperties from './ObjectProperties.vue'

// spec platform/main-window "Edit in the properties panel" AC7 (US-174, design D3 and D8): name and description of a diagram, catalog and dashboard

enableAutoUnmount(afterEach)
const mounted: VueWrapper[] = []
const diagram = diagramView([]).diagram
const DASHBOARD = { id: 'b0000000-0000-4000-8000-000000000001', name: 'Landscape', description: '', scope: 'instance', owner: { id: 3, displayName: 'Kurt' }, version: 1, widgets: [], canEdit: true }

interface Store {
  name: string
  description: string
  version: number
}

function backend(taken?: string) {
  const stores: Record<string, Store> = {
    diagram: { name: diagram.name, description: diagram.description ?? '', version: diagram.version },
    catalog: { name: CATALOG.name, description: CATALOG.description, version: 1 },
    dashboard: { name: DASHBOARD.name, description: DASHBOARD.description, version: DASHBOARD.version },
  }
  const writes: { path: string; version: string | null; body: Record<string, unknown> }[] = []
  const respond = (status: number, body: unknown) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    const kind = path.startsWith('/api/v1/diagrams/') ? 'diagram' : path.startsWith('/api/v1/catalogs/') ? 'catalog' : 'dashboard'
    const store = stores[kind]!
    const full = () => ({ ...(kind === 'diagram' ? diagram : kind === 'catalog' ? CATALOG : DASHBOARD), ...store })
    if ((init?.method ?? 'GET') === 'GET') return respond(200, full())
    const version = new Headers(init?.headers).get('If-Match')
    const body = JSON.parse(String(init?.body)) as { name: string; description: string | null }
    writes.push({ path, version, body })
    if (version !== `"${store.version}"`) return respond(412, { type: 'urn:oea:problem:stale-version', title: 'x', status: 412, currentVersion: store.version })
    if (taken && body.name === taken) return respond(422, { type: 'urn:oea:problem:catalog-name-taken', title: 'x', status: 422, invalidFields: ['name'], detail: 'Name taken' })
    store.name = body.name
    store.description = body.description ?? ''
    store.version += 1
    return respond(200, full())
  }) as typeof fetch
  return { fetchFn, stores, writes }
}

async function show(kind: 'diagram' | 'catalog' | 'dashboard', taken?: string, permissions = ME_DETAILS_ARCHITECT) {
  session.me = { ...permissions, permissions: [...permissions.permissions, { permission: 'catalog:manage' }] } as never
  const api = backend(taken)
  const subject = { kind, id: kind === 'diagram' ? diagram.id : kind === 'catalog' ? CATALOG.id : DASHBOARD.id, name: api.stores[kind]!.name }
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(ObjectProperties, { props: { subject, visible: true, fetchFn: api.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api }
}

beforeEach(() => {
  knownPrincipal.key = 'user:11'
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  dropDraft()
  knownPrincipal.key = undefined
  navigation.tree = undefined
})

const typeName = async (wrapper: VueWrapper, name: string) => {
  await wrapper.get('[data-testid="properties-name-input"]').setValue(name)
  await flushPromises()
}
const submit = async (wrapper: VueWrapper) => {
  await wrapper.get('[data-testid="properties-form"]').trigger('submit')
  await flushPromises()
}

describe('ObjectProperties editing', () => {
  it.each(['diagram', 'catalog', 'dashboard'] as const)('saves the name of a %s with its version and announces the change', async (kind) => {
    const { wrapper, api } = await show(kind)
    const saved: ObjectSaved[] = []
    const off = onObjectSaved((entry) => saved.push(entry))
    const before = api.stores[kind]!.version
    await typeName(wrapper, 'Renamed')
    await submit(wrapper)
    off()
    expect(api.writes).toHaveLength(1)
    expect(api.writes[0]!.version).toBe(`"${before}"`)
    expect(api.stores[kind]!.name).toBe('Renamed')
    expect(saved).toEqual([expect.objectContaining({ kind, from: before, to: before + 1, name: 'Renamed' })])
    expect(wrapper.get('[data-testid="properties-name"]').text()).toBe('Renamed')
    expect(hasDraft()).toBe(false)
    // a catalog and a dashboard keep their scope: the contract asks for it on every change (US-184)
    expect(api.writes[0]!.body.scope).toBe(kind === 'diagram' ? undefined : 'instance')
  })

  it('shows no inputs without the permission', async () => {
    session.me = { ...ME_DETAILS_ARCHITECT, permissions: [{ permission: 'entity:read' }] } as never
    const api = backend()
    const router = testRouter()
    await router.push('/')
    const wrapper = mount(ObjectProperties, { props: { subject: { kind: 'diagram', id: diagram.id, name: 'x' }, visible: true, fetchFn: api.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    expect(wrapper.find('[data-testid="properties-form"]').exists()).toBe(false)
  })

  it('shows a name that is taken at the name field and keeps the input', async () => {
    const { wrapper, api } = await show('catalog', 'Taken')
    await typeName(wrapper, 'Taken')
    await submit(wrapper)
    expect(wrapper.get('[data-testid="properties-field-name"]').text()).toContain('Name taken')
    expect((wrapper.get('[data-testid="properties-name-input"]').element as HTMLInputElement).value).toBe('Taken')
    expect(api.stores.catalog!.name).toBe(CATALOG.name)
    expect(hasDraft()).toBe(true)
  })

  it('reads again on 412 and sends the own value with the new version', async () => {
    const { wrapper, api } = await show('dashboard')
    await typeName(wrapper, 'Mine')
    api.stores.dashboard!.version += 1
    api.stores.dashboard!.description = 'Theirs'
    await submit(wrapper)
    expect(api.writes.map((write) => write.version)).toEqual([`"${DASHBOARD.version}"`, `"${DASHBOARD.version + 1}"`])
    expect(api.stores.dashboard!.name).toBe('Mine')
  })

  it.each([
    ['one character', 'N'],
    ['255 characters', 'n'.repeat(255)],
  ])('lets a name of %s be saved, and the field stops at 255', async (_label, name) => {
    const { wrapper, api } = await show('diagram')
    await typeName(wrapper, name)
    await submit(wrapper)
    expect(api.stores.diagram!.name).toBe(name)
    expect(wrapper.get('[data-testid="properties-name-input"]').attributes('maxlength')).toBe('255')
  })

  it('discards the input and keeps the stored values', async () => {
    const { wrapper, api } = await show('catalog')
    await typeName(wrapper, 'Typed')
    await wrapper.get('[data-testid="properties-discard"]').trigger('click')
    await flushPromises()
    expect((wrapper.get('[data-testid="properties-name-input"]').element as HTMLInputElement).value).toBe(CATALOG.name)
    expect(api.writes).toHaveLength(0)
    expect(hasDraft()).toBe(false)
  })

  it('stores nothing when the save finds a change of the same field, and stores the own value next', async () => {
    const { wrapper, api } = await show('catalog')
    await typeName(wrapper, 'Mine')
    api.stores.catalog!.version += 1
    api.stores.catalog!.name = 'Theirs'
    await submit(wrapper)
    expect(api.stores.catalog!.name).toBe('Theirs')
    expect(wrapper.get('[data-testid="edit-notice-name"]').text()).toContain('Theirs')
    await submit(wrapper)
    expect(api.stores.catalog!.name).toBe('Mine')
  })
})
