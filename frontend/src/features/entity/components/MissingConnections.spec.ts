import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { setLanguage } from '../../../i18n'
import type { EntitySelection } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { DOMAIN_RULE } from '../../../test/catalogs'
import { DOMAIN_LABEL as LABEL, withDomainRule as withRule } from '../../../test/mandatoryConnections'
import { diagramApi, diagramView, ME_DIAGRAM_WRITER, shape } from '../../../test/diagrams'
import { entityViewApi, ME_DETAILS_ARCHITECT, ME_DETAILS_READER, SAP, sapDetails, SOLUTION_ID, solutionDetails } from '../../../test/entityDetails'
import { testRouter } from '../../../test/router'
import EntityDetailsPanel from '../../diagram/components/EntityDetailsPanel.vue'
import { fromView } from '../../diagram/state/canvasModel'
import EntityProperties from './EntityProperties.vue'
import MandatoryConnectionInput from './MandatoryConnectionInput.vue'

// spec repository/mandatory-connections "Add a missing connection in the properties panel" and diagram/diagram-entity-details "Mandatory
// connection in the details panel" (US-069, design D6 of us-069-capture-entity-in-catalog)
let wrapper: VueWrapper | undefined

const at = (testId: string) => wrapper!.find(`[data-testid="${testId}"]`)
async function add(value?: { label: string; value: string }) {
  if (value) wrapper!.findComponent(MandatoryConnectionInput).vm.$emit('update:modelValue', value)
  await flushPromises()
  await at('missing-connection-add').trigger('click')
  await flushPromises()
}
const SALES = { label: 'Sales', value: '902' }

beforeEach(() => setLanguage('en'))
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  session.me = undefined
  document.body.innerHTML = ''
})

describe('the properties panel of an entity without its mandatory connection', () => {
  async function show(me: unknown = ME_DETAILS_ARCHITECT, options: { details?: Parameters<typeof sapDetails>[0]; reject?: { status: number; message?: string }; subject?: EntitySelection } = {}) {
    session.me = me as never
    const state = { connected: false, posts: [] as unknown[], reject: options.reject }
    const fetchFn = withRule(entityViewApi({ details: { [SAP]: sapDetails(options.details) }, solution: { [SAP]: solutionDetails() } } as never), state)
    wrapper = mount(EntityProperties, { props: { subject: options.subject ?? { kind: 'entity', entityId: SAP, name: 'SAP ERP' }, visible: true, fetchFn }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    await flushPromises()
    return state
  }

  it('adds the connection at once and loses the mark', async () => {
    const state = await show()
    expect(at('properties-incomplete').text()).toContain(LABEL)
    expect(at('missing-connection').text()).toContain(LABEL)
    await add(SALES)
    expect(state.posts).toEqual([{ connectionMetatypeId: DOMAIN_RULE.connectionMetatype.id, sourceId: SAP, targetId: 902 }])
    expect(at('missing-connection').exists()).toBe(false)
    expect(at('properties-incomplete').exists()).toBe(false)
  })

  it('offers it for an imported entity too, whose values are locked', async () => {
    await show(ME_DETAILS_ARCHITECT, { details: { sourcePackage: { packageId: 'p', version: '1', name: 'P' } } })
    expect(at('missing-connection').exists()).toBe(true)
    expect(at('properties-form').exists()).toBe(false)
  })

  it.each([
    [{ status: 422, message: 'Sales was deleted' }, 'Sales was deleted'],
    [{ status: 403 }, 'You may not add this connection.'],
    [{ status: 500 }, 'The connection could not be added.'],
  ])('shows why it was rejected: %j', async (reject, text) => {
    await show(ME_DETAILS_ARCHITECT, { reject })
    await add(SALES)
    expect(at('missing-connection').text()).toContain(text)
    expect(at('properties-incomplete').exists()).toBe(true)
  })

  it('sends nothing without a choice', async () => {
    const state = await show()
    await add()
    expect(state.posts).toEqual([])
    expect(at('missing-connection').text()).toContain('Choose an entity first.')
  })

  it('names it for a reader without an input', async () => {
    await show(ME_DETAILS_READER)
    expect(at('properties-incomplete').text()).toContain(LABEL)
    expect(at('missing-connection').exists()).toBe(false)
  })

  it('offers nothing for a deleted entity and in the state of a solution', async () => {
    await show(ME_DETAILS_ARCHITECT, { details: { deleted: true, deletedAt: '2027-01-01T00:00:00Z' } })
    expect(at('missing-connection').exists()).toBe(false)
    wrapper!.unmount()
    await show(ME_DETAILS_ARCHITECT, { subject: { kind: 'entity', entityId: SAP, name: 'SAP ERP', solution: { id: SOLUTION_ID, name: 'Cloud' } } })
    expect(at('missing-connection').exists()).toBe(false)
  })
})

describe('the details panel of the canvas', () => {
  async function show(editable = true) {
    const state = { connected: false, posts: [] as unknown[] }
    const fetchFn = withRule(diagramApi({ me: ME_DIAGRAM_WRITER, shapes: [shape()] }), state)
    wrapper = mount(EntityDetailsPanel, { props: { diagramId: diagramView().diagram.id, shape: fromView(shape({ missingMandatory: [LABEL] })), editable, fetchFn }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    await flushPromises()
    return state
  }
  const missing = () => wrapper!.emitted('completeness')!.at(-1)![1]

  it('counts the connection as missing until it exists', async () => {
    const state = await show()
    expect(missing()).toEqual([LABEL])
    await add(SALES)
    expect(state.posts).toHaveLength(1)
    expect(missing()).toEqual([])
    expect(at('missing-connection').exists()).toBe(false)
    expect(wrapper!.emitted('loaded')!.at(-1)![0]).toMatchObject({ missingMandatory: [] })
  })

  it('reads again when the connection was drawn on the canvas', async () => {
    const state = await show()
    state.connected = true
    await wrapper!.setProps({ shape: fromView(shape({ missingMandatory: [] })) })
    await flushPromises()
    expect(missing()).toEqual([])
  })

  it('offers a reader no input', async () => {
    await show(false)
    expect(at('missing-connection').exists()).toBe(false)
    expect(at('details-missing').text()).toContain(LABEL)
  })

  it('does not hold a new entity back, which needs its ID for the connection', async () => {
    await show()
    const saved = fromView(shape())
    await wrapper!.setProps({ shape: { ...saved, entityId: undefined, newEntity: { key: 'n1', metatypeId: saved.metatypeId, name: 'New', properties: {} } } as never })
    await flushPromises()
    expect(missing()).not.toContain(LABEL)
    expect(at('missing-connection').exists()).toBe(false)
  })
})
