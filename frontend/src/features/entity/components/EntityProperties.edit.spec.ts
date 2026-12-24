import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { dropDraft, hasDraft } from '../../../shared/editing/panelInputs'
import { emitLive } from '../../../shared/live/live'
import { detailsState } from '../../../shared/state/entityDetails'
import type { EntitySelection } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { knownPrincipal } from '../../../shared/state/principal'
import { SAP, ME_DETAILS_ARCHITECT } from '../../../test/entityDetails'
import { PROPERTY_COST, PROPERTY_OWNER, panelBackend, type PanelBackend, type PanelBackendOptions } from '../../../test/entityPanel'
import type { RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import EntityProperties from './EntityProperties.vue'

// spec platform/main-window "Edit in the properties panel" (US-174, design D1, D2, D4, D5, D6, D7 of us-174-edit-in-properties-panel)

enableAutoUnmount(afterEach)
const ERP: EntitySelection = { kind: 'entity', entityId: SAP, name: 'SAP ERP' }
const mounted: VueWrapper[] = []

async function show(options: PanelBackendOptions = {}) {
  const recorded: RecordedRequest[] = []
  const backend = panelBackend({ ...options, recorded })
  const router = testRouter()
  await router.push('/catalog')
  const wrapper = mount(EntityProperties, { props: { subject: ERP, visible: true, fetchFn: backend.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, backend, recorded }
}

const input = (wrapper: VueWrapper, field: string) => wrapper.get(`[data-field="${field}"] input, [data-field="${field}"] textarea`)
const type = async (wrapper: VueWrapper, field: string, value: string) => {
  await input(wrapper, field).setValue(value)
  await flushPromises()
}
const save = async (wrapper: VueWrapper) => {
  await wrapper.get('[data-testid="properties-form"]').trigger('submit')
  await flushPromises()
}
const hint = (change: object) => ({ type: 'changes', entities: [{ id: SAP, metatypeId: 'x' }], catalogs: [], dashboards: [], solutions: [], all: false, ...change }) as never

beforeEach(() => {
  session.me = ME_DETAILS_ARCHITECT as never
  knownPrincipal.key = 'user:11'
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  detailsState.stack = []
  dropDraft()
  knownPrincipal.key = undefined
})

describe('EntityProperties editing', () => {
  it('shows inputs for what the person may change and the value of what is restricted as text', async () => {
    const { wrapper } = await show()
    expect(wrapper.find('[data-testid="properties-name-input"]').exists()).toBe(true)
    expect(input(wrapper, PROPERTY_OWNER).attributes('disabled')).toBeUndefined()
    // a restricted value shows no input and no value
    expect(wrapper.get('[data-testid="properties-restricted-Cost center"]').text()).toBe('Restricted')
    expect(wrapper.find(`[data-field="${PROPERTY_COST}"] input`).exists()).toBe(false)
    // no buttons while nothing differs
    expect(wrapper.find('[data-testid="properties-buttons"]').exists()).toBe(false)
  })

  it('shows no form where nothing is writable', async () => {
    const { wrapper } = await show({ writable: [], nameWritable: false })
    expect(wrapper.find('[data-testid="properties-form"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="properties-description"]').text()).toBe('The enterprise resource planning system')
  })

  it('saves a changed value with the version, sends only what differs and shows the new version', async () => {
    const { wrapper, backend } = await show()
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    expect(wrapper.find('[data-testid="properties-buttons"]').exists()).toBe(true)
    await save(wrapper)
    expect(backend.patches).toHaveLength(1)
    expect(backend.patches[0]!.version).toBe('"4"')
    expect(backend.patches[0]!.body).toEqual({ properties: [{ propertyDefId: PROPERTY_OWNER, value: 'Treasury' }] })
    expect(backend.state.values[PROPERTY_OWNER]).toBe('Treasury')
    expect(wrapper.get('[data-testid="properties-version"]').text()).toBe('5')
    expect(wrapper.find('[data-testid="properties-buttons"]').exists()).toBe(false)
    expect(hasDraft()).toBe(false)
  })

  it('names a rejected value at its field, keeps every input and changes nothing', async () => {
    const { wrapper, backend } = await show()
    await type(wrapper, PROPERTY_OWNER, '')
    await type(wrapper, 'description', 'New text')
    await save(wrapper)
    expect(wrapper.get(`[data-testid="properties-field-Owner"]`).text()).toContain('Owner is required')
    expect(backend.state.description).toBe('The enterprise resource planning system')
    expect((input(wrapper, 'description').element as HTMLTextAreaElement).value).toBe('New text')
    expect(hasDraft()).toBe(true)
  })

  it.each([
    ['one character', 'N', true],
    ['255 characters', 'n'.repeat(255), true],
    ['256 characters', 'n'.repeat(256), false],
    ['blank', '   ', false],
  ])('name of %s is %s', async (_label, name, accepted) => {
    const { wrapper, backend } = await show()
    await type(wrapper, 'name', name)
    await save(wrapper)
    expect(backend.state.name === name).toBe(accepted)
    if (!accepted) expect(wrapper.get('[data-testid="properties-field-name"]').text()).toContain('The name has 1 to 255 characters')
  })

  it('merges a change of another person into the form: own value stays, the notice offers both', async () => {
    const { wrapper, backend } = await show()
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    backend.otherSaves({ values: { [PROPERTY_OWNER]: 'Legal' } })
    emitLive(hint({}))
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 400))
    await flushPromises()
    expect((input(wrapper, PROPERTY_OWNER).element as HTMLInputElement).value).toBe('Treasury')
    expect(wrapper.find(`[data-testid="edit-notice-${PROPERTY_OWNER}"]`).exists()).toBe(true)
    await wrapper.get(`[data-testid="edit-takeover-${PROPERTY_OWNER}"]`).trigger('click')
    expect((input(wrapper, PROPERTY_OWNER).element as HTMLInputElement).value).toBe('Legal')
    expect(wrapper.find(`[data-testid="edit-notice-${PROPERTY_OWNER}"]`).exists()).toBe(false)
  })

  it('reads again on 412, lays the own values over the new version and sends again', async () => {
    const { wrapper, backend } = await show()
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    // another person saved another field between the read and the save
    backend.staleOnce({ description: 'Changed by someone else' })
    await save(wrapper)
    expect(backend.patches.map((patch) => patch.version)).toEqual(['"4"', '"5"'])
    expect(backend.state.values[PROPERTY_OWNER]).toBe('Treasury')
    expect(backend.state.description).toBe('Changed by someone else')
  })

  it('keeps what is typed while the save runs and offers it as an input afterwards', async () => {
    const { wrapper, backend } = await show()
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    const original = backend.fetchFn
    let release: (() => void) | undefined
    const gate = new Promise<void>((resolve) => (release = resolve))
    await wrapper.setProps({
      fetchFn: (async (input: RequestInfo | URL, init?: RequestInit) => {
        if (init?.method === 'PATCH') await gate
        return original(input, init)
      }) as typeof fetch,
    })
    const saving = wrapper.get('[data-testid="properties-form"]').trigger('submit')
    await flushPromises()
    await type(wrapper, 'description', 'Typed during the save')
    release?.()
    await saving
    await flushPromises()
    expect((input(wrapper, 'description').element as HTMLTextAreaElement).value).toBe('Typed during the save')
    expect(backend.state.description).toBe('The enterprise resource planning system')
    expect(wrapper.find('[data-testid="properties-buttons"]').exists()).toBe(true)
  })

  it('keeps the inputs when the entity is deleted meanwhile and says so', async () => {
    const { wrapper, backend } = await show()
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    backend.rejectNext(404, {})
    await save(wrapper)
    expect(wrapper.find('[data-testid="properties-gone-meanwhile"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="properties-save"]').attributes('disabled')).toBeDefined()
    expect(hasDraft()).toBe(true)
    // without the inputs nothing is left to show
    await wrapper.get('[data-testid="properties-discard"]').trigger('click')
    expect(wrapper.find('[data-testid="properties-gone"]').exists()).toBe(true)
    expect(hasDraft()).toBe(false)
  })

  it('stores nothing when the save finds a change of the same value, and stores the own value next', async () => {
    const { wrapper, backend } = await show()
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    backend.staleOnce({ values: { [PROPERTY_OWNER]: 'Legal' } })
    await save(wrapper)
    expect(backend.state.values[PROPERTY_OWNER]).toBe('Legal')
    expect(wrapper.get(`[data-testid="edit-notice-${PROPERTY_OWNER}"]`).text()).toContain('Legal')
    await save(wrapper)
    expect(backend.state.values[PROPERTY_OWNER]).toBe('Treasury')
  })

  it('shows 403 at the form and changes no input', async () => {
    const { wrapper, backend } = await show()
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    backend.rejectNext(403, { type: 'urn:oea:problem:forbidden' })
    await save(wrapper)
    expect(wrapper.get('[data-testid="properties-message"]').text()).toContain('You may not change this value')
    expect((input(wrapper, PROPERTY_OWNER).element as HTMLInputElement).value).toBe('Treasury')
  })

  it('discards the inputs and forgets the draft', async () => {
    const { wrapper } = await show()
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    expect(hasDraft()).toBe(true)
    await wrapper.get('[data-testid="properties-discard"]').trigger('click')
    await flushPromises()
    expect((input(wrapper, PROPERTY_OWNER).element as HTMLInputElement).value).toBe('Finance')
    expect(hasDraft()).toBe(false)
  })

  it('finds the inputs of the same person after a remount and not those of another person', async () => {
    const { wrapper, backend } = await show()
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    wrapper.unmount()
    const again = mount(EntityProperties, { props: { subject: ERP, visible: true, fetchFn: backend.fetchFn }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(again)
    await flushPromises()
    expect((input(again, PROPERTY_OWNER).element as HTMLInputElement).value).toBe('Treasury')
    again.unmount()
    knownPrincipal.key = 'user:12'
    const other = mount(EntityProperties, { props: { subject: ERP, visible: true, fetchFn: backend.fetchFn }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(other)
    await flushPromises()
    expect((input(other, PROPERTY_OWNER).element as HTMLInputElement).value).toBe('Finance')
  })

  it('announces the saved entity to the other views at once', async () => {
    const { wrapper } = await show()
    const seen: unknown[] = []
    const { onLive } = await import('../../../shared/live/live')
    const off = onLive((event) => seen.push(event))
    await type(wrapper, PROPERTY_OWNER, 'Treasury')
    await save(wrapper)
    off()
    expect(seen.some((event) => (event as { type: string; entities?: { id: number }[] }).type === 'changes' && (event as { entities: { id: number }[] }).entities.some((entity) => entity.id === SAP))).toBe(true)
  })
})

export type { PanelBackend }
