import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { jumpState, requestField } from '../../../shared/state/jump'
import { clearSelection } from '../../../shared/state/selection'
import { diagramApi, diagramView, ME_DIAGRAM_READER, ME_DIAGRAM_WRITER, PROP_HOSTED_ON, PROP_STATUS, shape } from '../../../test/diagrams'
import { testRouter } from '../../../test/router'
import { fromView } from '../state/canvasModel'
import EntityDetailsPanel from './EntityDetailsPanel.vue'

// spec platform/message-log "Jump to the field" (US-172 AC4, design D8 of us-172-message-log): the panel of the canvas
enableAutoUnmount(afterEach)
const ERP = fromView(shape())

async function mountPanel(editable: boolean, field: string) {
  const fetchFn = diagramApi({ me: editable ? ME_DIAGRAM_WRITER : ME_DIAGRAM_READER, shapes: [shape()] })
  requestField({ entityId: ERP.entityId, field })
  const wrapper = mount(EntityDetailsPanel, {
    props: { diagramId: diagramView().diagram.id, shape: ERP, editable, fetchFn },
    global: { plugins: [ui, testRouter()] },
    attachTo: document.body,
  })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  jumpState.field = undefined
  jumpState.announcement = ''
  clearSelection()
})

describe('the cursor in the field of the canvas panel', () => {
  it.each([
    ['the status', PROP_STATUS],
    ['a reference', PROP_HOSTED_ON],
  ])('is in the input of %s for a writer, and the request ends', async (_name, field) => {
    const wrapper = await mountPanel(true, field)
    const group = wrapper.get(`[data-field="${field}"]`)
    expect(group.element.contains(document.activeElement)).toBe(true)
    expect(document.activeElement?.tagName).not.toBe('ASIDE')
    expect(jumpState.field).toBeUndefined()
  })

  it.each([['name'], ['description']])('is in the input of the %s', async (field) => {
    const wrapper = await mountPanel(true, field)
    expect(wrapper.get(`[data-field="${field}"]`).element.contains(document.activeElement)).toBe(true)
    expect(document.activeElement?.tagName).not.toBe('ASIDE')
  })

  it('focuses the group for a reader and says that the field cannot be changed', async () => {
    const wrapper = await mountPanel(false, PROP_STATUS)
    expect(document.activeElement).toBe(wrapper.get(`[data-field="${PROP_STATUS}"]`).element)
    expect(wrapper.get('[data-testid="details-jump"]').text()).toBe('You may view the values, but not change them.')
    expect(jumpState.field).toBeUndefined()
  })

  it('focuses the panel when the field is no longer there', async () => {
    const wrapper = await mountPanel(true, 'a1000000-0000-4000-8000-0000000000ff')
    expect(document.activeElement).toBe(wrapper.get('[data-testid="entity-details"]').element)
    expect(wrapper.get('[data-testid="details-jump"]').text()).toBe('The field is no longer there.')
  })
})
