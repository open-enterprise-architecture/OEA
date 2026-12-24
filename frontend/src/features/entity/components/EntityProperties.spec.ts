import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import { detailsState } from '../../../shared/state/entityDetails'
import type { EntitySelection } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { entityViewApi, ME_DETAILS_READER, SAP, sapDetails, SOLUTION_ID, solutionDetails, type EntityViewApiOptions } from '../../../test/entityDetails'
import type { RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import EntityProperties from './EntityProperties.vue'

// spec diagram/diagram-entity-details "Properties panel" (US-170, design D5 of us-170-main-window)

const mounted: VueWrapper[] = []
const ERP: EntitySelection = { kind: 'entity', entityId: SAP, name: 'SAP ERP' }

async function show(subject: EntitySelection = ERP, options: EntityViewApiOptions = {}, visible = true) {
  const recorded: RecordedRequest[] = []
  const fetchFn = entityViewApi({ details: { [SAP]: sapDetails() }, ...options, recorded })
  const router = testRouter()
  await router.push('/catalog')
  const wrapper = mount(EntityProperties, { props: { subject, visible, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router, recorded, fetchFn }
}

const hint = (change: object) => ({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: [], all: false, ...change }) as never
const reads = (recorded: RecordedRequest[]) => recorded.filter((request) => /details/.test(request.path)).map((request) => request.path)

beforeEach(() => {
  session.me = ME_DETAILS_READER as never
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  detailsState.stack = []
})

describe('EntityProperties', () => {
  it('shows the current state: name, metatype, version, description and the values', async () => {
    const { wrapper } = await show()
    expect(wrapper.get('[data-testid="properties-heading"]').text()).toBe('Current state')
    expect(wrapper.get('[data-testid="properties-name"]').text()).toContain('SAP ERP')
    expect(wrapper.get('[data-testid="properties-metatype"]').text()).toBe('Application Component')
    expect(wrapper.get('[data-testid="properties-version"]').text()).toBe('4')
    expect(wrapper.get('[data-testid="properties-description"]').text()).toBe('The enterprise resource planning system')
    expect(wrapper.get('[data-testid="properties-value-Owner"]').text()).toBe('Finance')
  })

  it('shows "Restricted" for a value the reader may not read, and nothing of it', async () => {
    const { wrapper } = await show()
    expect(wrapper.get('[data-testid="properties-value-Cost center"]').text()).toBe('Restricted')
  })

  it('names the missing mandatory values and omits the note when none are missing', async () => {
    const missing = await show(ERP, { details: { [SAP]: sapDetails({ missingMandatory: ['Owner', 'Status'] }) } })
    expect(missing.wrapper.get('[data-testid="properties-incomplete"]').text()).toContain('Owner, Status')
    const complete = await show()
    expect(complete.wrapper.find('[data-testid="properties-incomplete"]').exists()).toBe(false)
  })

  it('says it while loading, then shows the content', async () => {
    const recorded: RecordedRequest[] = []
    const fetchFn = entityViewApi({ details: { [SAP]: sapDetails() }, recorded })
    const wrapper = mount(EntityProperties, { props: { subject: ERP, visible: true, fetchFn }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(wrapper)
    expect(wrapper.find('[data-testid="properties-loading"]').exists()).toBe(true)
    await flushPromises()
    expect(wrapper.find('[data-testid="properties-loading"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="properties-metatype"]').exists()).toBe(true)
  })

  it('says that an entity is not available (404) and that a read failed (500), without content', async () => {
    const gone = await show({ kind: 'entity', entityId: 999, name: 'Gone' })
    expect(gone.wrapper.find('[data-testid="properties-gone"]').exists()).toBe(true)
    expect(gone.wrapper.find('[data-testid="properties-metatype"]').exists()).toBe(false)
    // a server error is a failure, not "gone"
    const broken = mount(EntityProperties, {
      props: { subject: ERP, visible: true, fetchFn: (async () => new Response('{}', { status: 500, headers: { 'Content-Type': 'application/problem+json' } })) as typeof fetch },
      global: { plugins: [ui, testRouter()] },
      attachTo: document.body,
    })
    mounted.push(broken)
    await flushPromises()
    expect(broken.find('[data-testid="properties-failed"]').exists()).toBe(true)
  })

  it('shows a deleted entity as deleted', async () => {
    const { wrapper } = await show(ERP, { details: { [SAP]: sapDetails({ deleted: true, deletedAt: '2026-12-01T10:00:00Z' }) } })
    expect(wrapper.find('[data-testid="properties-deleted"]').exists()).toBe(true)
  })

  it('shows the state in a solution with its lifecycle', async () => {
    const solution = { id: SOLUTION_ID, name: 'CRM Replacement' }
    const { wrapper } = await show(
      { kind: 'entity', entityId: SAP, name: 'ERP-Core', solution },
      { solutionDetails: { [`e${SAP}`]: solutionDetails() } },
    )
    expect(wrapper.get('[data-testid="properties-heading"]').text()).toBe('State in CRM Replacement')
    expect(wrapper.get('[data-testid="properties-lifecycle"]').text()).toBe('Modified by the solution')
    expect(wrapper.get('[data-testid="properties-name"]').text()).toContain('ERP-Core 2')
  })

  it('shows a proposed entity by its delta and offers the history of the delta', async () => {
    const solution = { id: SOLUTION_ID, name: 'CRM Replacement' }
    const delta = 'a1000000-0000-4000-8000-000000000001'
    const { wrapper, router } = await show(
      { kind: 'entity', deltaId: delta, name: 'New system', solution },
      { solutionDetails: { [`d${delta}`]: solutionDetails({ id: 0 as never, name: 'New system', lifecycle: 'proposed', deltaId: delta }) } },
    )
    expect(wrapper.find('[data-testid="properties-proposed"]').exists()).toBe(true)
    await wrapper.get('[data-testid="properties-history"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/solutions/${SOLUTION_ID}/deltas/${delta}/history`)
  })

  // US-177: a proposed entity has no ID; it reads again on a hint naming its solution, not on another solution's
  describe('a proposed entity', () => {
    const solution = { id: SOLUTION_ID, name: 'CRM Replacement' }
    const delta = 'a1000000-0000-4000-8000-000000000001'
    const proposed = (name: string) => ({ solutionDetails: { [`d${delta}`]: solutionDetails({ id: 0 as never, name, lifecycle: 'proposed', deltaId: delta }) } })
    const subject: EntitySelection = { kind: 'entity', deltaId: delta, name: 'New system', solution }

    it('reads again on a hint naming its solution and shows the new name', async () => {
      const { wrapper, recorded } = await show(subject, proposed('New system'))
      expect(reads(recorded)).toHaveLength(1)
      emitLive(hint({ solutions: ['5d000000-0000-4000-8000-0000000000ff'] }))
      await flushPromises()
      expect(reads(recorded)).toHaveLength(1)
      emitLive(hint({ solutions: [SOLUTION_ID] }))
      await vi.waitFor(() => expect(reads(recorded)).toHaveLength(2))
      expect(wrapper.get('[data-testid="properties-name"]').text()).toContain('New system')
    })

    it('shows a proposal that was removed meanwhile as not available', async () => {
      const options: EntityViewApiOptions = proposed('New system')
      const { wrapper, recorded } = await show(subject, options)
      for (const key of Object.keys(options.solutionDetails!)) delete (options.solutionDetails as Record<string, unknown>)[key]
      emitLive(hint({ solutions: [SOLUTION_ID] }))
      await vi.waitFor(() => expect(wrapper.find('[data-testid="properties-gone"]').exists()).toBe(true))
      expect(reads(recorded).length).toBeGreaterThan(1)
    })

    it('reads nothing for a hint while collapsed and once when it is shown', async () => {
      const { wrapper, recorded } = await show(subject, proposed('New system'))
      await wrapper.setProps({ visible: false })
      emitLive(hint({ solutions: [SOLUTION_ID] }))
      await flushPromises()
      expect(reads(recorded)).toHaveLength(1)
      await wrapper.setProps({ visible: true })
      await vi.waitFor(() => expect(reads(recorded)).toHaveLength(2))
    })
  })

  it('opens the history with the page it came from, and the details dialog', async () => {
    const { wrapper, router } = await show()
    await wrapper.get('[data-testid="properties-details"]').trigger('click')
    expect(detailsState.stack.at(-1)).toMatchObject({ entityId: SAP })
    await wrapper.get('[data-testid="properties-history"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/entities/${SAP}/history`)
    expect(router.currentRoute.value.query.from).toBe('/catalog')
  })

  it('reads nothing while hidden and reads the selection once on becoming visible', async () => {
    const { wrapper, recorded } = await show(ERP, {}, false)
    expect(reads(recorded)).toEqual([])
    await wrapper.setProps({ visible: true })
    await flushPromises()
    expect(reads(recorded)).toEqual([`/api/v1/entities/${SAP}/details`])
    // hiding and showing again does not read the same subject again
    await wrapper.setProps({ visible: false })
    await wrapper.setProps({ visible: true })
    await flushPromises()
    expect(reads(recorded)).toHaveLength(1)
  })

  it('does not show the old content when another entity was selected while hidden', async () => {
    const other = sapDetails({ id: 105, name: 'Other', version: 9 })
    const { wrapper, recorded } = await show(ERP, { details: { [SAP]: sapDetails(), 105: other } })
    await wrapper.setProps({ visible: false })
    await wrapper.setProps({ subject: { kind: 'entity', entityId: 105, name: 'Other' } })
    await flushPromises()
    expect(reads(recorded)).toHaveLength(1)
    expect(wrapper.find('[data-testid="properties-version"]').exists()).toBe(false)
    await wrapper.setProps({ visible: true })
    await flushPromises()
    expect(wrapper.get('[data-testid="properties-version"]').text()).toBe('9')
  })

  it('drops the answer of an earlier selection when two selections follow quickly', async () => {
    const resolvers: Record<number, (value: Response) => void> = {}
    const slow = ((input: RequestInfo | URL) => {
      const id = Number(/entities\/(\d+)\/details/.exec(String(input))![1])
      return new Promise<Response>((resolve) => (resolvers[id] = resolve))
    }) as unknown as typeof fetch
    const answer = (id: number, version: number) => resolvers[id]!(new Response(JSON.stringify(sapDetails({ id, name: `E${id}`, version })), { status: 200, headers: { 'Content-Type': 'application/json' } }))
    const wrapper = mount(EntityProperties, { props: { subject: { kind: 'entity', entityId: 1, name: 'E1' }, visible: true, fetchFn: slow }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(wrapper)
    await wrapper.setProps({ subject: { kind: 'entity', entityId: 2, name: 'E2' } })
    answer(2, 22)
    await flushPromises()
    // the answer of the first selection arrives last and is dropped
    answer(1, 11)
    await flushPromises()
    expect(wrapper.get('[data-testid="properties-version"]').text()).toBe('22')
    expect(wrapper.get('[data-testid="properties-name"]').text()).toContain('E2')
  })

  it('keeps the content when a name in it is clicked and opens the history on a double click', async () => {
    const { wrapper, router } = await show(ERP, { details: { [SAP]: sapDetails() } })
    const name = wrapper.get('[data-testid="properties-name"] [data-testid="entity-name"]')
    await name.trigger('click')
    expect(wrapper.find('[data-testid="properties-metatype"]').exists()).toBe(true)
    await name.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/entities/${SAP}/history`)
  })

  it('joins no presence: it opens no connection', async () => {
    const { recorded } = await show()
    expect(recorded.every((request) => !/presence|collaboration|\/ws/.test(request.path))).toBe(true)
  })

  it('reads again for a hint about the entity and not for one about another', async () => {
    const { recorded } = await show()
    emitLive(hint({ entities: [{ id: SAP + 1000, metatypeId: 'x' }] }))
    emitLive(hint({ entities: [{ id: SAP, metatypeId: 'x' }] }))
    await vi.waitFor(() => expect(reads(recorded)).toHaveLength(2))
  })

  it('reads nothing for a hint while hidden, and shows the newest state on expanding', async () => {
    const { wrapper, recorded } = await show()
    await wrapper.setProps({ visible: false })
    emitLive(hint({ entities: [{ id: SAP, metatypeId: 'x' }] }))
    await flushPromises()
    expect(reads(recorded)).toHaveLength(1)
    await wrapper.setProps({ visible: true })
    await vi.waitFor(() => expect(reads(recorded)).toHaveLength(2))
  })
})
