import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { METATYPE_CARRIES, METATYPE_FLOW, diagramApi, ME_DIAGRAM_WRITER } from '../../../test/diagrams'
import { testRouter } from '../../../test/router'
import { NO_N_EDITS } from '../state/nConnections'
import NConnectionPanel from './NConnectionPanel.vue'

const mounted: VueWrapper[] = []

async function panel(props: Record<string, unknown>) {
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(NConnectionPanel, {
    props: { diagramId: 'd0000000-0000-4000-8000-000000000001', metatypeId: METATYPE_FLOW, title: 'SAP ERP → DWH', metatypeName: 'Flow', counts: [], canAdd: true, canRemove: true, edits: NO_N_EDITS, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER }), ...props },
    global: { plugins: [ui, router] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

// spec diagram/n-connections "Add and remove n-connections": the panel of a connection that is not saved yet
describe('NConnectionPanel', () => {
  it('disables "Add" while the connection of the edge is not saved', async () => {
    const wrapper = await panel({ edgeConnectionId: undefined })
    expect(wrapper.get('[data-testid="n-add"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-testid="n-panel-unsaved"]').text()).toContain('Save the connection first')
    expect(wrapper.find('[data-testid="n-remove"]').exists()).toBe(false)
  })

  it('enables "Add" for a saved connection and offers the types that may start at it', async () => {
    const wrapper = await panel({ edgeConnectionId: 21 })
    expect(wrapper.get('[data-testid="n-add"]').attributes('disabled')).toBeUndefined()
    await wrapper.get('[data-testid="n-add"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="n-add-form"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="n-add-no-types"]').exists()).toBe(false)
    expect(METATYPE_CARRIES).toBeTruthy()
  })

  it('says that no type may start at a connection of a type without such types', async () => {
    const wrapper = await panel({ edgeConnectionId: 21, metatypeId: 'c9999999-0000-4000-8000-000000000001' })
    await wrapper.get('[data-testid="n-add"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="n-add-no-types"]').text()).toContain('No connection type may start at this connection')
  })
})
