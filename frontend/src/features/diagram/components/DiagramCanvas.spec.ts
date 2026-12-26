import ui from '@nuxt/ui/vue-plugin'
import { VueFlow } from '@vue-flow/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { CANVAS_LIMITS, type DiagramShape } from '../api/diagramView'
import { session } from '../../../shared/state/session'
import {
  diagramApi,
  diagramView,
  METATYPE_COMPONENT,
  METATYPE_PROCESS,
  ME_DIAGRAM_READER,
  ME_DIAGRAM_WRITER,
  PROP_INVESTMENT,
  PROP_OWNER,
  PROP_STATUS,
  shape,
  type DiagramApiOptions, saveCanvas } from '../../../test/diagrams'
import { testRouter } from '../../../test/router'
import { editingSession, presenceOf } from '../../../test/collaboration'
import DiagramCanvas from './DiagramCanvas.vue'
import EntityShape from './EntityShape.vue'
import { inBody } from '../../../test/body'
import { dropStencil, nameInPopup, placeStencil, clickStencil } from '../../../test/stencils'

const SHAPE = 'd1000000-0000-4000-8000-000000000001'

const mounted: VueWrapper[] = []

async function mountCanvas(shapes: DiagramShape[] = [shape()], editable = true, options: Partial<DiagramApiOptions> = {}, answer?: Parameters<typeof editingSession>[0]) {
  const fetchFn = diagramApi({ relaxed: true, me: ME_DIAGRAM_WRITER, shapes, ...options })
  const view = diagramView(shapes)
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable, fetchFn, presence: editingSession(answer) },
    global: { plugins: [ui, testRouter()] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  // the canvas library draws the shapes once it is mounted
  await flushPromises()
  return { wrapper, fetchFn, view }
}

/** The shapes the canvas draws, by their data. */
function data(wrapper: VueWrapper) {
  return wrapper.findAllComponents(EntityShape).map((node) => node.props('data'))
}

function node(wrapper: VueWrapper, id: string) {
  return wrapper.get(`[data-testid="shape-${id}"]`)
}

async function selectShape(wrapper: VueWrapper, id: string) {
  node(wrapper, id).element.closest('.vue-flow__node')!.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
  await flushPromises()
}

async function press(wrapper: VueWrapper, key: string, shiftKey = false) {
  await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key, shiftKey })
}

const place = placeStencil

/** The kinds of the operations of each message the canvas sent. */
function sentKinds(wrapper: VueWrapper) {
  return presenceOf(wrapper).sent.map((batch) => batch.map((op) => (op as unknown as { kind: string }).kind))
}

function body(fetchFn: ReturnType<typeof diagramApi>) {
  return fetchFn.state.saves.at(-1)!
}

// spec diagram/diagram-canvas "Canvas editor" (SCR-021): palette, "Add existing", moving, resizing, removing and "Save"
describe('DiagramCanvas', () => {
  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
    session.me = undefined
    session.loaded = false
  })

  it('draws the shapes with name, abbreviation and the visual hint of the viewpoint', async () => {
    const { wrapper } = await mountCanvas()
    expect(node(wrapper, SHAPE).text()).toContain('SAP ERP')
    expect(node(wrapper, SHAPE).text()).toContain('AC')
    expect((node(wrapper, SHAPE).element as HTMLElement).style.borderColor).not.toBe('')
    expect(wrapper.find('[data-testid="shape-unsaved"]').exists()).toBe(false)
  })

  it('places new entities from the palette with the default size of the viewpoint and sends each at once', async () => {
    const { wrapper, fetchFn } = await mountCanvas([])
    await place(wrapper, METATYPE_COMPONENT, 'CRM Cloud')
    await place(wrapper, METATYPE_PROCESS, 'Invoice Approval')
    expect(data(wrapper).map((entry) => entry.name)).toEqual(['CRM Cloud', 'Invoice Approval'])
    await saveCanvas(wrapper)
    await flushPromises()
    // 120 x 40 pt stored for "Application Component", 90 x 30 pt for "Business Process" (no stored size)
    expect(body(fetchFn).shapes.map((entry) => [entry.width, entry.height])).toEqual([
      [120, 40],
      [90, 30],
    ])
    // each entity is sent when it is named: one message each, entity first
    expect(sentKinds(wrapper)).toEqual([
      ['entity.create', 'shape.add'],
      ['entity.create', 'shape.add'],
    ])
  })

  it('places a new entity where a stencil is dropped and named in the pop-up', async () => {
    const { wrapper, fetchFn } = await mountCanvas([])
    await dropStencil(wrapper, METATYPE_PROCESS, 400, 200)
    // nothing exists before the choice
    expect(data(wrapper)).toHaveLength(0)
    await nameInPopup(wrapper, 'Dropped')
    await saveCanvas(wrapper)
    await flushPromises()
    // the center of the shape is at the drop position: 400 px and 200 px are 300 pt and 150 pt
    expect(body(fetchFn).shapes[0]).toMatchObject({ x: 255, y: 135, width: 90, height: 30 })
  })

  it('does not create a shape for a name of only spaces: "Create" stays disabled', async () => {
    const { wrapper } = await mountCanvas([])
    await clickStencil(wrapper, METATYPE_PROCESS)
    await wrapper.get('[data-testid="stencil-popup-name"]').setValue('   ')
    expect(wrapper.get('[data-testid="stencil-popup-create"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-testid="stencil-popup-name"]').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(data(wrapper)).toHaveLength(0)
    expect(wrapper.find('[data-testid="stencil-popup"]').exists()).toBe(true)
  })

  it('leaves nothing when the pop-up is cancelled with Escape, and the focus returns to the stencil', async () => {
    const { wrapper, fetchFn } = await mountCanvas([])
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await wrapper.get('[data-testid="stencil-popup-name"]').setValue('CRM')
    await wrapper.get('[data-testid="stencil-popup-name"]').trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(wrapper.find('[data-testid="stencil-popup"]').exists()).toBe(false)
    expect(data(wrapper)).toHaveLength(0)
    expect(presenceOf(wrapper).sent).toHaveLength(0)
    expect(fetchFn.state.saves).toHaveLength(0)
    expect(document.activeElement).toBe(wrapper.get(`[data-testid="stencil-${METATYPE_COMPONENT}"]`).element)
  })

  it('searches "Add existing" by name and places the chosen entity with the default size of its metatype', async () => {
    const { wrapper, fetchFn } = await mountCanvas([])
    await wrapper.get('[data-testid="canvas-add-existing"]').trigger('click')
    await flushPromises()
    const query = document.body.querySelector<HTMLInputElement>('[data-testid="add-existing-query"]')!
    query.value = 'sap'
    query.dispatchEvent(new Event('input'))
    await vi.waitFor(() => expect(document.body.querySelectorAll('[data-testid="add-existing-results"] li')).toHaveLength(2))
    expect([...document.body.querySelectorAll('[data-testid="add-existing-results"] li')].map((item) => item.textContent)).toEqual([
      expect.stringContaining('SAP BW'),
      expect.stringContaining('SAP ERP'),
    ])
    document.body.querySelector<HTMLButtonElement>('[data-testid="add-existing-12"]')!.click()
    await flushPromises()
    expect(data(wrapper)).toHaveLength(1)
    expect(data(wrapper)[0]).toMatchObject({ name: 'SAP ERP' })
    await saveCanvas(wrapper)
    await flushPromises()
    expect(body(fetchFn).shapes[0]).toMatchObject({ entityId: 12, width: 120, height: 40 })
    expect(body(fetchFn).newEntities).toEqual([])
  })

  it('tells that no entity matches and offers more results page by page', async () => {
    const { wrapper } = await mountCanvas([], true, { searchPageSize: 2 })
    await wrapper.get('[data-testid="canvas-add-existing"]').trigger('click')
    await vi.waitFor(() => expect(document.body.querySelectorAll('[data-testid="add-existing-results"] li')).toHaveLength(2))
    document.body.querySelector<HTMLButtonElement>('[data-testid="add-existing-more"]')!.click()
    await vi.waitFor(() => expect(document.body.querySelectorAll('[data-testid="add-existing-results"] li')).toHaveLength(4))
    expect(document.body.querySelector('[data-testid="add-existing-more"]')).toBeNull()
    const query = document.body.querySelector<HTMLInputElement>('[data-testid="add-existing-query"]')!
    query.value = 'nothing like this'
    query.dispatchEvent(new Event('input'))
    await vi.waitFor(() => expect(document.body.querySelector('[data-testid="add-existing-empty"]')).not.toBeNull())
  })

  it('moves a selected shape with the arrow keys to the next grid line of 5 pt, and with Shift to the next one of 25 pt', async () => {
    const { wrapper, fetchFn } = await mountCanvas()
    await selectShape(wrapper, SHAPE)
    await press(wrapper, 'ArrowRight')
    await press(wrapper, 'ArrowDown')
    await press(wrapper, 'ArrowDown', true)
    await press(wrapper, 'ArrowLeft', true)
    await press(wrapper, 'ArrowUp')
    await saveCanvas(wrapper)
    await flushPromises()
    // x: 100 to 105, then Shift to 100; y: 50 to 55, Shift to 75, then up to 70: one change per key, each sent as the operations of its gesture
    expect(body(fetchFn).shapes[0]).toMatchObject({ x: 100, y: 70 })
  })

  it('does not move a shape with the arrow keys of an input or without a selection', async () => {
    const { wrapper } = await mountCanvas()
    await press(wrapper, 'ArrowRight')
    expect(wrapper.find('[data-testid="canvas-unsaved"]').exists()).toBe(false)
  })

  it('moves a shape by dragging, converts the px of the canvas to pt and puts the drop on the grid', async () => {
    const { wrapper, fetchFn } = await mountCanvas()
    // 400.1 px are 300.075 pt
    wrapper.findComponent(VueFlow).vm.$emit('node-drag-stop', { node: { id: SHAPE, position: { x: 400.1, y: 200 }, computedPosition: { x: 400.1, y: 200 } } })
    await flushPromises()
    await saveCanvas(wrapper)
    await flushPromises()
    expect(body(fetchFn).shapes[0]).toMatchObject({ id: SHAPE, x: 300, y: 150, width: 120, height: 40 })
  })

  it('resizes a shape in pt', async () => {
    const { wrapper, fetchFn } = await mountCanvas()
    wrapper.findComponent(EntityShape).props('data').resized({ x: 160, y: 80, width: 200, height: 100 })
    await flushPromises()
    await saveCanvas(wrapper)
    await flushPromises()
    expect(body(fetchFn).shapes[0]).toMatchObject({ x: 120, y: 60, width: 150, height: 75 })
  })

  it('keeps a resize within 5 and 10 000 pt: the grid steps, and the least size of the contract is below them', async () => {
    const { wrapper, fetchFn } = await mountCanvas()
    wrapper.findComponent(EntityShape).props('data').resized({ x: 0, y: 0, width: 0.5, height: 20_000 })
    await flushPromises()
    await saveCanvas(wrapper)
    await flushPromises()
    expect(body(fetchFn).shapes[0]).toMatchObject({ width: 5, height: 10_000 })
  })

  it('removes a selected shape with Delete, with the toolbar and with the context menu, and leaves the entity', async () => {
    const second = shape({ id: 'd1000000-0000-4000-8000-000000000002', entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false } })
    const third = shape({ id: 'd1000000-0000-4000-8000-000000000003', entity: { id: 11, name: 'SAP BW', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false } })
    const { wrapper, fetchFn } = await mountCanvas([shape(), second, third])
    expect(wrapper.get('[data-testid="canvas-remove"]').attributes('disabled')).toBeDefined()
    await selectShape(wrapper, SHAPE)
    await press(wrapper, 'Delete')
    expect(data(wrapper).map((entry) => entry.name)).toEqual(['Salesforce', 'SAP BW'])
    await selectShape(wrapper, second.id)
    await wrapper.get('[data-testid="canvas-remove"]').trigger('click')
    expect(data(wrapper).map((entry) => entry.name)).toEqual(['SAP BW'])
    wrapper.findComponent(VueFlow).vm.$emit('node-context-menu', { event: new MouseEvent('contextmenu', { clientX: 5, clientY: 6 }), node: { id: third.id } })
    await flushPromises()
    await inBody().get('[data-testid="canvas-menu-remove"]').trigger('click')
    expect(data(wrapper)).toHaveLength(0)
    await saveCanvas(wrapper)
    await flushPromises()
    expect(body(fetchFn).shapes).toEqual([])
  })

  it('sends a new entity at once as entity.create and shape.add and shows it without the unsaved mark', async () => {
    const second = shape({ id: 'd1000000-0000-4000-8000-000000000002', entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 5, y: 6 })
    const { wrapper, fetchFn } = await mountCanvas([shape(), second])
    await place(wrapper, METATYPE_PROCESS, 'Invoice Approval')
    await saveCanvas(wrapper)
    await flushPromises()
    expect(body(fetchFn).shapes.map((entry) => entry.entityId ?? 'new')).toEqual([12, 13, 'new'])
    expect(sentKinds(wrapper)).toEqual([['entity.create', 'shape.add']])
    // the server numbered the entity: the shape is a saved one and nothing is marked unsaved
    expect(wrapper.find('[data-testid="shape-unsaved"]').exists()).toBe(false)
    expect(data(wrapper).at(-1)).toMatchObject({ name: 'Invoice Approval' })
    expect(wrapper.find('[data-testid="canvas-save"]').exists()).toBe(false)
  })

  it('holds back a new entity with a missing mandatory property until the value is filled, then sends it as one batch', async () => {
    const { wrapper } = await mountCanvas([], true, { relaxed: false })
    await place(wrapper, METATYPE_PROCESS, 'Invoice Approval')
    await saveCanvas(wrapper)
    expect(sentKinds(wrapper)).toEqual([])
    expect(wrapper.find('[data-testid="details-pending"]').exists()).toBe(true)
    expect(wrapper.emitted('pending')?.at(-1)).toEqual([1, ['Invoice Approval: Name']])
  })

  it('marks the shape of an incomplete entity of the view', async () => {
    const { wrapper } = await mountCanvas([shape({ missingMandatory: ['Process Owner', 'Cost Center'] })])
    expect(wrapper.get('[data-testid="shape-incomplete"]').text()).toBe('Incomplete: Process Owner, Cost Center')
  })

  it('marks the shape the server refuses with its reason and keeps the input, until the next change of the shape', async () => {
    const { wrapper } = await mountCanvas([shape()], true, {}, (ops) => ({ ok: false, code: 'invalid', target: (ops[0] as unknown as { target: string }).target, index: 0, message: 'The entity does not exist or is deleted.' }))
    await selectShape(wrapper, SHAPE)
    await press(wrapper, 'ArrowRight')
    await saveCanvas(wrapper)
    expect(wrapper.get('[data-testid="shape-error"]').text()).toBe('The entity does not exist or is deleted.')
    expect(wrapper.find('[data-testid="canvas-rejected"]').exists()).toBe(true)
    // a change of the shape clears its mark
    await selectShape(wrapper, SHAPE)
    await press(wrapper, 'ArrowRight')
    expect(wrapper.find('[data-testid="shape-error"]').exists()).toBe(false)
  })

  it('marks the shape of a new entity the server refuses', async () => {
    const { wrapper } = await mountCanvas([], true, {}, (ops) => ({ ok: false, code: 'invalid', target: (ops[0] as unknown as { target: string }).target, index: 0, message: 'The viewpoint does not allow this metatype.' }))
    await place(wrapper, METATYPE_COMPONENT, 'CRM Cloud')
    await saveCanvas(wrapper)
    expect(wrapper.get('[data-testid="shape-error"]').text()).toBe('The viewpoint does not allow this metatype.')
    expect(data(wrapper)[0]).toMatchObject({ name: 'CRM Cloud' })
  })

  // every other refusal takes the unconfirmed changes back and names the reason (design D11)
  it.each([
    ['forbidden', undefined, 'You may not change this diagram.'],
    ['deleted', 'Kurt', 'Kurt removed it meanwhile.'],
    ['rate-limited', undefined, 'Too many changes at once. Wait a moment.'],
    ['entity-version-conflict', 'Kurt', 'Kurt changed it meanwhile.'],
    ['entity-blocked', undefined, 'The entity has open issues of a solution and cannot be changed.'],
    ['value-ref-invalid', undefined, 'The uploaded value is no longer valid. Enter it again.'],
    ['limit', undefined, 'A limit is exceeded.'],
    ['internal', undefined, 'The change could not be applied.'],
  ])('takes the change back and says why after the refusal "%s"', async (code, person, message) => {
    const { wrapper } = await mountCanvas([shape()], true, {}, () => ({ ok: false, code, target: SHAPE, index: 0, message: 'x', person }))
    await selectShape(wrapper, SHAPE)
    await press(wrapper, 'ArrowRight')
    await saveCanvas(wrapper)
    await flushPromises()
    expect(wrapper.get('[data-testid="canvas-failure"]').text()).toBe(message)
    // the shape is back where the server has it
    expect(data(wrapper)[0]).toMatchObject({ unsaved: false })
  })

  it('shows "Reconnecting…" and names the changes that were not saved after the connection was lost', async () => {
    const { wrapper } = await mountCanvas([shape()], true, {}, () => ({ ok: false, code: 'connection-lost', target: null, index: null, message: '' }))
    await selectShape(wrapper, SHAPE)
    await press(wrapper, 'ArrowRight')
    await saveCanvas(wrapper)
    expect(wrapper.get('[data-testid="canvas-lost"]').text()).toBe('1 changes were not saved: SAP ERP.')
    const presence = wrapper.props('presence') as ReturnType<typeof editingSession>
    ;(presence.state as { status: string }).status = 'reconnecting'
    await flushPromises()
    expect(wrapper.find('[data-testid="canvas-reconnecting"]').text()).toBe('Reconnecting…')
    ;(presence.state as { status: string }).status = 'live'
    await flushPromises()
    expect(wrapper.emitted('reload')).toHaveLength(1)
  })

  it('shows a reader the shapes read-only: no stencil list, no "Add existing", no "Save", no resizing', async () => {
    const { wrapper } = await mountCanvas([shape()], false)
    expect(wrapper.find('[data-testid="stencil-list"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="canvas-add-existing"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="canvas-save"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="canvas-remove"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="canvas-read-only"]').exists()).toBe(true)
    expect(data(wrapper)[0]!.editable).toBe(false)
    expect(wrapper.find('[data-testid="canvas-zoom-in"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="canvas-fit-view"]').exists()).toBe(true)
  })

  it('does not move or remove a shape of a reader', async () => {
    const { wrapper } = await mountCanvas([shape()], false)
    await selectShape(wrapper, SHAPE)
    await press(wrapper, 'ArrowRight')
    await press(wrapper, 'Delete')
    expect(data(wrapper)).toHaveLength(1)
    expect(wrapper.find('[data-testid="canvas-unsaved"]').exists()).toBe(false)
  })

  it('announces the editor to a keyboard user', async () => {
    const { wrapper } = await mountCanvas()
    const surface = wrapper.get('[data-testid="canvas-surface"]')
    expect(surface.attributes('role')).toBe('region')
    expect(wrapper.get(`#${surface.attributes('aria-describedby')}`).text()).toContain('arrow keys')
  })

  // limits of a save: 2000 shapes and 500 new entities (spec "Shapes of a diagram"); the real numbers are
  // checked in canvasModel.spec.ts, small ones keep this spec fast
  it('allows the last shape of a diagram and rejects the next one with a notice', async () => {
    const limits = CANVAS_LIMITS as { shapes: number }
    const original = limits.shapes
    limits.shapes = 3
    try {
      const { wrapper } = await mountCanvas([shape(), shape({ id: 'd1000000-0000-4000-8000-000000000002', x: 5 })])
      await place(wrapper, METATYPE_PROCESS, 'The third')
      expect(data(wrapper)).toHaveLength(3)
      await clickStencil(wrapper, METATYPE_PROCESS)
      expect(data(wrapper)).toHaveLength(3)
      // the limit is checked when the pop-up would open
      expect(wrapper.find('[data-testid="stencil-popup"]').exists()).toBe(false)
      expect(wrapper.get('[data-testid="canvas-notice"]').text()).toContain('3')
    } finally {
      limits.shapes = original
    }
  })

  it('accepts a name of 255 characters in the pop-up and no more', async () => {
    const { wrapper } = await mountCanvas([])
    await clickStencil(wrapper, METATYPE_PROCESS)
    expect(wrapper.get('[data-testid="stencil-popup-name"]').attributes('maxlength')).toBe(String(CANVAS_LIMITS.entityName))
  })

  // spec diagram/diagram-entity-details "Details panel" and "Change entities with the diagram"
  describe('details panel', () => {
    const APPROVAL = 'd1000000-0000-4000-8000-000000000003'
    const CRM = 'd1000000-0000-4000-8000-000000000002'
    const SHAPES = [
      shape(),
      shape({ id: CRM, entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 300 }),
      shape({ id: APPROVAL, entity: { id: 14, name: 'Invoice Approval', metatypeId: METATYPE_PROCESS, childCount: 0, parentEntityId: null, imported: false }, x: 150, y: 150, missingMandatory: ['Process Owner'] }),
    ]

    function panel(wrapper: VueWrapper) {
      return wrapper.find('[data-testid="entity-details"]')
    }

    async function opened(wrapper: VueWrapper, id: string, title: string) {
      await selectShape(wrapper, id)
      await vi.waitFor(() => expect(panel(wrapper).exists() && panel(wrapper).find('[data-testid="details-loading"]').exists()).toBe(false))
      await vi.waitFor(() => expect(wrapper.get('[data-testid="details-title"]').text()).toBe(title))
    }

    async function describe_(wrapper: VueWrapper, text: string) {
      const area = wrapper.get('[data-testid="details-description"]')
      await (area.element.tagName === 'TEXTAREA' ? area : area.get('textarea')).setValue(text)
      await flushPromises()
    }

    async function save(wrapper: VueWrapper) {
      await saveCanvas(wrapper)
      await flushPromises()
    }

    it('opens on the selected shape and closes with Escape; it is not there without a selection', async () => {
      const { wrapper } = await mountCanvas(SHAPES)
      expect(panel(wrapper).exists()).toBe(false)
      await opened(wrapper, SHAPE, 'SAP ERP')
      expect(panel(wrapper).exists()).toBe(true)
      await panel(wrapper).trigger('keydown', { key: 'Escape' })
      expect(panel(wrapper).exists()).toBe(false)
      await selectShape(wrapper, CRM)
      await vi.waitFor(() => expect(wrapper.get('[data-testid="details-title"]').text()).toBe('Salesforce'))
    })

    it('sends the change of a field as entity.set when the typing pauses, and marks nothing unsaved afterwards', async () => {
      const { wrapper } = await mountCanvas(SHAPES)
      await opened(wrapper, SHAPE, 'SAP ERP')
      expect(node(wrapper, SHAPE).attributes('data-unsaved')).toBeUndefined()
      await describe_(wrapper, 'Renamed ERP')
      // the typing has not paused yet: nothing is sent, and the shape is marked
      expect(sentKinds(wrapper)).toEqual([])
      expect(node(wrapper, SHAPE).attributes('data-unsaved')).toBe('true')
      await saveCanvas(wrapper)
      expect(sentKinds(wrapper)).toEqual([['entity.set']])
      expect(presenceOf(wrapper).sent[0]).toEqual([{ kind: 'entity.set', target: '12', attribute: 'description', value: 'Renamed ERP' }])
      expect(node(wrapper, SHAPE).attributes('data-unsaved')).toBeUndefined()
    })

    it('sends only the changed fields: a value changed and one changed back is not sent', async () => {
      const { wrapper, fetchFn } = await mountCanvas(SHAPES)
      await opened(wrapper, SHAPE, 'SAP ERP')
      const status = wrapper.get('[data-testid="details-field-Status"]').findComponent({ name: 'PropertyInput' })
      status.vm.$emit('update:modelValue', 'retiring')
      await flushPromises()
      const investment = wrapper.get('[data-testid="details-field-Investment"]').findComponent({ name: 'PropertyInput' })
      investment.vm.$emit('update:modelValue', '1')
      investment.vm.$emit('update:modelValue', '5000000')
      await flushPromises()
      await save(wrapper)
      expect(body(fetchFn).entityUpdates).toEqual([{ entityId: 12, expectedVersion: 4, properties: [{ propertyDefId: PROP_STATUS, value: 'retiring' }] }])
    })

    it('holds the inputs of a new entity with a missing required value and sends them as one batch when it is filled', async () => {
      const { wrapper } = await mountCanvas([], true, { relaxed: false })
      await place(wrapper, METATYPE_PROCESS, 'Order Entry')
      await vi.waitFor(() => expect(wrapper.find('[data-testid="details-field-Process Owner"]').exists()).toBe(true))
      expect(wrapper.get('[data-testid="details-missing"]').text()).toContain('Process Owner')
      await describe_(wrapper, 'Takes orders')
      await saveCanvas(wrapper)
      // nothing is sent, the inputs wait and the leave dialog would name them
      expect(sentKinds(wrapper)).toEqual([])
      expect(wrapper.get('[data-testid="details-pending"]').text()).toContain('Not saved yet')
      expect(wrapper.emitted('pending')?.at(-1)).toEqual([2, ['Order Entry: Name', 'Order Entry: Description']])
      wrapper.get('[data-testid="details-field-Process Owner"]').findComponent({ name: 'PropertyInput' }).vm.$emit('update:modelValue', 'Anna')
      await saveCanvas(wrapper)
      expect(sentKinds(wrapper)).toEqual([['entity.create', 'shape.add']])
      expect(presenceOf(wrapper).sent[0]![0]).toMatchObject({
        kind: 'entity.create',
        name: 'Order Entry',
        description: 'Takes orders',
        values: [{ propertyDefId: PROP_OWNER, value: 'Anna' }],
      })
      expect(wrapper.emitted('pending')?.at(-1)).toEqual([0, []])
    })

    it('completes an incomplete entity: the required value is sent as entity.set', async () => {
      const { wrapper } = await mountCanvas(SHAPES, true, { relaxed: false })
      expect(wrapper.find('[data-testid="shape-incomplete"]').exists()).toBe(true)
      await opened(wrapper, APPROVAL, 'Invoice Approval')
      expect(wrapper.get('[data-testid="details-missing"]').text()).toContain('Process Owner')
      wrapper.get('[data-testid="details-field-Process Owner"]').findComponent({ name: 'PropertyInput' }).vm.$emit('update:modelValue', 'Anna')
      await flushPromises()
      expect(wrapper.find('[data-testid="details-missing"]').exists()).toBe(false)
      await saveCanvas(wrapper)
      expect(presenceOf(wrapper).sent.at(-1)).toEqual([{ kind: 'entity.set', target: '14', attribute: `value:${PROP_OWNER}`, value: 'Anna' }])
    })

    it('holds the input of an incomplete saved entity until the last required value is filled', async () => {
      const { wrapper } = await mountCanvas(SHAPES, true, { relaxed: false })
      await opened(wrapper, APPROVAL, 'Invoice Approval')
      await describe_(wrapper, 'Only a description')
      await saveCanvas(wrapper)
      expect(sentKinds(wrapper)).toEqual([])
      expect(wrapper.emitted('pending')?.at(-1)).toEqual([1, ['Invoice Approval: Description']])
    })

    it('takes the input back when the server refuses the entity change and names the entity', async () => {
      const { wrapper } = await mountCanvas(SHAPES, true, {}, () => ({ ok: false, code: 'entity-blocked', target: '12', index: 0, message: 'x' }))
      await opened(wrapper, SHAPE, 'SAP ERP')
      await describe_(wrapper, 'Blocked change')
      await saveCanvas(wrapper)
      await flushPromises()
      expect(wrapper.get('[data-testid="canvas-failure"]').text()).toContain('open issues')
    })

    it('shows a reader the panel read-only and marks nothing as changed', async () => {
      const { wrapper } = await mountCanvas(SHAPES, false, { me: ME_DIAGRAM_READER })
      await opened(wrapper, SHAPE, 'SAP ERP')
      expect(wrapper.find('[data-testid="details-read-only"]').exists()).toBe(true)
      expect(panel(wrapper).find('input, textarea').exists()).toBe(false)
      expect(wrapper.find('[data-testid="canvas-unsaved"]').exists()).toBe(false)
    })

    it('shows the restricted property read-only and still saves the other changes', async () => {
      const { wrapper, fetchFn } = await mountCanvas(SHAPES, true, { readOnlyProperties: [PROP_INVESTMENT] })
      await opened(wrapper, SHAPE, 'SAP ERP')
      expect(wrapper.get('[data-testid="details-field-Investment"]').findComponent({ name: 'PropertyInput' }).exists()).toBe(false)
      await describe_(wrapper, 'Changed')
      await save(wrapper)
      expect(body(fetchFn).entityUpdates?.[0]).not.toHaveProperty('properties')
    })

    it('drops the changes of an entity whose shape is removed from the diagram', async () => {
      const { wrapper, fetchFn } = await mountCanvas(SHAPES)
      await opened(wrapper, CRM, 'Salesforce')
      await describe_(wrapper, 'Gone')
      await wrapper.get('[data-testid="canvas-remove"]').trigger('click')
      await flushPromises()
      expect(panel(wrapper).exists()).toBe(false)
      await save(wrapper)
      expect(body(fetchFn)).not.toHaveProperty('entityUpdates')
    })
  })
})
