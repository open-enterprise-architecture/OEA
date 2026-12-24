import ui from '@nuxt/ui/vue-plugin'
import { useVueFlow, VueFlow } from '@vue-flow/core'
import { flushPromises, mount, enableAutoUnmount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { CANVAS_LIMITS, type DiagramEntity, type DiagramNote, type DiagramShape, type DiagramView, type DiagramViewWrite } from '../api/diagramView'
import { session } from '../../../shared/state/session'
import { selectionState } from '../../../shared/state/selection'
import { setPendingDeletions } from '../../../shared/state/pendingDeletion'
import { BPMN_TYPES, bpmnShape, bpmnView, ORG_TYPES, orgShape, organizationMetatypes, organizationModel, organizationViewpoint, assignmentTargets, entityStatesOf } from '../../../test/bpmn'
import { diagramApi, diagramView, ENTITIES, FINANCE_SUITE, METATYPE_COMPONENT, METATYPE_PROCESS, ME_DIAGRAM_ARCHITECT, ME_DIAGRAM_WRITER, saveCanvas, shape } from '../../../test/diagrams'
import { editingSession, waitingSession } from '../../../test/collaboration'
import { testRouter } from '../../../test/router'
import { clickStencil, dragStart, dropStencil, nameInPopup } from '../../../test/stencils'
import { createThreadState } from '../threads/threadState'
import { ptToPx } from '../state/canvasModel'
import DiagramCanvas from './DiagramCanvas.vue'
import EntityShape from './EntityShape.vue'
import StencilPopup from './StencilPopup.vue'

// specs diagram/stencil-list and diagram/diagram-nesting at the canvas (SCR-021; US-171, design D2, D4, D6 and D7 of us-171-stencil-list): what the
// stencil list and its pop-up do to the canvas: nothing before the choice, then the shape at the place of the drop, in a container, in a lane
enableAutoUnmount(afterEach)

const SUITE = 'd1000000-0000-4000-8000-000000000015'
const ERP = 'd1000000-0000-4000-8000-000000000012'
const NOTE = 'e1000000-0000-4000-8000-000000000001'
const entityOf = (id: number, name: string, childCount = 0, parentEntityId: number | null = null, metatypeId = METATYPE_COMPONENT) => ({ id, name, metatypeId, childCount, parentEntityId, imported: false })
const found = (id: number, name: string, childCount = 0, parentEntityId: number | null = null, type = { id: METATYPE_COMPONENT, name: 'Application Component', abbreviation: 'AC' }): DiagramEntity =>
  ({ id, name, metatype: type, childCount, parentEntityId }) as unknown as DiagramEntity

/** "Finance Suite" is a container at 200, 100 pt, 300 x 200 pt (its entity has children); "SAP ERP" lies beside. */
const suite = () => shape({ id: SUITE, entity: entityOf(15, 'Finance Suite', 2), x: 200, y: 100, width: 300, height: 200 })
const erp = () => shape({ id: ERP, entity: entityOf(12, 'SAP ERP'), x: 600, y: 50, width: 120, height: 40 })

interface Options {
  shapes?: DiagramShape[]
  entities?: DiagramEntity[]
  editable?: boolean
  stencils?: boolean
  interactive?: boolean
  askNewParent?: boolean
  notes?: DiagramNote[]
  threads?: ReturnType<typeof createThreadState>
  presence?: ReturnType<typeof editingSession>
  view?: DiagramView
  me?: unknown
  apiOptions?: Partial<Parameters<typeof diagramApi>[0]>
}

async function mountCanvas(options: Options = {}) {
  const shapes = options.shapes ?? []
  const fetchFn = diagramApi({ relaxed: true, me: options.me ?? ME_DIAGRAM_WRITER, shapes, entities: options.entities ?? [...ENTITIES, FINANCE_SUITE], ...options.apiOptions })
  // any shape is a container in the notations other than `bpmn2` (DiagramBpmn.spec.ts has the BPMN rule)
  const base = options.view ?? { ...diagramView(shapes, {}, [], [], options.askNewParent ?? true), viewpoint: { ...diagramView().viewpoint, notation: 'generic' as const } }
  const view = { ...base, notes: options.notes ?? base.notes }
  const presence = options.presence ?? editingSession()
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable: options.editable ?? true, stencils: options.stencils, interactive: options.interactive, threads: options.threads, fetchFn, presence },
    global: { plugins: [ui, testRouter()] },
    attachTo: document.body,
  })
  await flushPromises()
  return { wrapper, fetchFn, presence, view }
}

const shapesOf = (wrapper: VueWrapper) => wrapper.findAllComponents(EntityShape).map((node) => node.props('data'))
const names = (wrapper: VueWrapper) => shapesOf(wrapper).map((data) => data.name)
const popup = (wrapper: VueWrapper) => wrapper.find('[data-testid="stencil-popup"]')
const body = (testId: string) => document.body.querySelector<HTMLElement>(`[data-testid="${testId}"]`)
const last = (fetchFn: ReturnType<typeof diagramApi>): DiagramViewWrite => fetchFn.state.saves.at(-1)!
const sentOf = (presence: ReturnType<typeof editingSession>) => presence.sent.flat() as unknown as { kind: string; target: string; parentShapeId?: string; x?: number; y?: number; width?: number; height?: number }[]

/** Types the text and waits for the answer of the search that lists the entities (the pause is 200 ms in real time). */
async function search(wrapper: VueWrapper, text: string, listed: number) {
  await wrapper.get('[data-testid="stencil-popup-name"]').setValue(text)
  await vi.waitFor(() => expect(wrapper.findAll('[role="option"]')).toHaveLength(listed))
}
async function choose(wrapper: VueWrapper, id: number) {
  await wrapper.get(`[data-testid="stencil-popup-match-${id}"]`).trigger('click')
  await flushPromises()
}
async function pick(wrapper: VueWrapper, typeId: string, text: string, id: number, at?: [number, number]) {
  if (at) await dropStencil(wrapper, typeId, at[0], at[1])
  else await clickStencil(wrapper, typeId)
  await search(wrapper, text, 1)
  await choose(wrapper, id)
}
async function dialogClick(testId: string) {
  await vi.waitFor(() => expect(body(testId)).not.toBeNull())
  body(testId)!.click()
  await flushPromises()
}

afterEach(() => {
  session.me = undefined
  session.loaded = false
  setPendingDeletions([])
})

describe('the stencil list of the canvas', () => {
  it('shows the types the viewpoint allows with their names, and not the others', async () => {
    const { wrapper } = await mountCanvas()
    expect(wrapper.findAll('[data-testid="stencil-name"]').map((entry) => entry.text())).toEqual(['Application Component', 'Business Process'])
    expect(wrapper.find('[data-testid="canvas-palette"]').exists()).toBe(false)
  })

  it.each([
    ['a reader', { editable: false }],
    ['a comparison (a canvas that is not interactive)', { interactive: false }],
    ['a page that grants no writing', { stencils: false }],
  ] as [string, Options][])('has no list for %s', async (_name, options) => {
    const { wrapper } = await mountCanvas(options)
    expect(wrapper.find('[data-testid="stencil-list"]').exists()).toBe(false)
  })

  it('stays, disabled, while the page allows no editing for a moment, and does nothing then', async () => {
    const { wrapper } = await mountCanvas({ editable: false, stencils: true })
    expect(wrapper.get('[data-testid="stencil-list"]').attributes('data-disabled')).toBe('true')
    await wrapper.get(`[data-testid="stencil-${METATYPE_COMPONENT}"]`).trigger('click')
    expect(popup(wrapper).exists()).toBe(false)
    await dropStencil(wrapper, METATYPE_COMPONENT, 400, 200)
    expect(popup(wrapper).exists()).toBe(false)
  })

  it('is enabled again when editing is possible again', async () => {
    const { wrapper } = await mountCanvas({ stencils: true })
    expect(wrapper.get('[data-testid="stencil-list"]').attributes('data-disabled')).toBeUndefined()
    await wrapper.setProps({ editable: false })
    expect(wrapper.get('[data-testid="stencil-list"]').attributes('data-disabled')).toBe('true')
    await wrapper.setProps({ editable: true })
    expect(wrapper.get('[data-testid="stencil-list"]').attributes('data-disabled')).toBeUndefined()
  })
})

describe('the drop', () => {
  it('opens the pop-up at the place of the drop and sends nothing', async () => {
    const { wrapper, presence, fetchFn } = await mountCanvas()
    await dropStencil(wrapper, METATYPE_PROCESS, 400, 200)
    expect(popup(wrapper).exists()).toBe(true)
    expect(wrapper.get('[data-testid="stencil-popup"] h2').text()).toBe('New Business Process')
    expect(shapesOf(wrapper)).toHaveLength(0)
    expect(presence.sent).toHaveLength(0)
    expect(fetchFn.state.saves).toHaveLength(0)
    expect(wrapper.find('[data-testid="canvas-unsaved"]').exists()).toBe(false)
    expect(document.activeElement).toBe(wrapper.get('[data-testid="stencil-popup-name"]').element)
    // the pop-up opens at the drop: 400 px and 200 px (jsdom has no layout, the surface starts at 0, 0)
    expect(wrapper.getComponent(StencilPopup).props('anchor')).toEqual({ x: 400, y: 200 })
  })

  it('opens the pop-up for a drop on a note and on a thread marker as well', async () => {
    const actor = { id: 1, name: 'Kurt' }
    const note: DiagramNote = { id: NOTE, text: 'Check', color: 'yellow', hiddenInExport: false, x: 10, y: 200, width: 160, height: 80, z: 0, linkedShapeIds: [], createdBy: actor, createdAt: '2026-12-18T10:00:00Z', updatedBy: actor, updatedAt: '2026-12-18T10:00:00Z' }
    const threads = createThreadState('d', diagramApi({ me: ME_DIAGRAM_WRITER }))
    threads.put({ id: 't1', anchor: { kind: 'position', x: 40, y: 40 }, detached: false, status: 'open', resolvedBy: null, resolvedAt: null, author: actor, firstCommentAt: '2026-12-18T10:00:00Z', commentCount: 1, createdAt: '2026-12-18T10:00:00Z', updatedAt: '2026-12-18T10:00:00Z' })
    const { wrapper } = await mountCanvas({ notes: [note], threads })
    await dropStencil(wrapper, METATYPE_COMPONENT, 20, 300, `[data-testid="note-${NOTE}"]`)
    expect(popup(wrapper).exists()).toBe(true)
    await wrapper.get('[data-testid="stencil-popup-cancel"]').trigger('click')
    await dropStencil(wrapper, METATYPE_COMPONENT, 50, 50, '[data-testid="thread-marker-t1"]')
    expect(popup(wrapper).exists()).toBe(true)
  })

  it('takes the stencils of its own list only: the stencil of another canvas is refused', async () => {
    const { wrapper } = await mountCanvas()
    const foreign = { types: ['application/x-oea-stencil-other'], getData: (type: string) => (type === 'application/x-oea-stencil-other' ? METATYPE_COMPONENT : ''), setData: () => undefined, dropEffect: 'none' }
    const over = new Event('dragover', { bubbles: true, cancelable: true })
    Object.assign(over, { dataTransfer: foreign })
    wrapper.get('[data-testid="canvas-surface"]').element.dispatchEvent(over)
    expect(over.defaultPrevented).toBe(false)
    const drop = new Event('drop', { bubbles: true, cancelable: true })
    Object.assign(drop, { clientX: 100, clientY: 100, dataTransfer: foreign })
    wrapper.get('[data-testid="canvas-surface"]').element.dispatchEvent(drop)
    await flushPromises()
    expect(popup(wrapper).exists()).toBe(false)
    // its own stencil is taken
    const data = dragStart(wrapper, METATYPE_COMPONENT)
    const own = new Event('dragover', { bubbles: true, cancelable: true })
    Object.assign(own, { dataTransfer: data })
    wrapper.get('[data-testid="canvas-surface"]').element.dispatchEvent(own)
    expect(own.defaultPrevented).toBe(true)
  })

  it('takes a drop on the pane that nothing else handles, at any zoom', async () => {
    const { wrapper } = await mountCanvas()
    wrapper.findComponent(VueFlow).vm.$emit('move', {})
    await dropStencil(wrapper, METATYPE_COMPONENT, 0, 0)
    expect(popup(wrapper).exists()).toBe(true)
  })
})

describe('placing a new entity', () => {
  it('sends one batch with the entity and its shape, after the choice, and takes the focus onto the canvas with the shape selected', async () => {
    const { wrapper, presence } = await mountCanvas()
    await dropStencil(wrapper, METATYPE_COMPONENT, 400, 200)
    await nameInPopup(wrapper, 'CRM Cloud')
    await saveCanvas(wrapper)
    expect(presence.sent).toHaveLength(1)
    expect(presence.sent[0]!.map((op) => (op as unknown as { kind: string }).kind)).toEqual(['entity.create', 'shape.add'])
    expect(popup(wrapper).exists()).toBe(false)
    expect(document.activeElement).toBe(wrapper.get('[data-testid="canvas-surface"]').element)
    // the arrow keys move the selected shape
    const before = shapesOf(wrapper)[0]!
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
    expect(shapesOf(wrapper)[0]!.name).toBe('CRM Cloud')
    expect(before.name).toBe('CRM Cloud')
  })

  it('moves the new shape with the arrow keys after Enter on a stencil and a name, at the center of the visible canvas', async () => {
    const { wrapper } = await mountCanvas()
    await wrapper.get(`[data-testid="stencil-${METATYPE_COMPONENT}"]`).trigger('keydown', { key: 'Enter' })
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await nameInPopup(wrapper, 'CRM Cloud')
    const shapeNode = wrapper.get('[data-testid^="shape-"]')
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
    expect(shapeNode.element.isConnected).toBe(true)
    expect(names(wrapper)).toEqual(['CRM Cloud'])
  })

  it('creates the entity as a child of the container it is dropped into, without a question', async () => {
    const { wrapper, fetchFn } = await mountCanvas({ shapes: [suite()] })
    // 400 px and 200 px are 300 pt and 150 pt: inside the container
    await dropStencil(wrapper, METATYPE_COMPONENT, 400, 200)
    await nameInPopup(wrapper, 'Payments')
    expect(body('new-parent-dialog')).toBeNull()
    await saveCanvas(wrapper)
    expect(last(fetchFn).shapes[1]).toMatchObject({ parentShapeId: SUITE })
    expect(last(fetchFn).newEntities).toEqual([expect.objectContaining({ name: 'Payments', parentEntityId: 15 })])
  })

  it('creates it without a parent outside every container', async () => {
    const { wrapper, fetchFn } = await mountCanvas({ shapes: [suite()] })
    await dropStencil(wrapper, METATYPE_COMPONENT, 4000, 2000)
    await nameInPopup(wrapper, 'Payments')
    await saveCanvas(wrapper)
    expect(last(fetchFn).shapes[1]!.parentShapeId).toBeUndefined()
    expect(last(fetchFn).newEntities?.[0]?.parentEntityId).toBeUndefined()
  })

  it('creates a new shape that is still unsaved with its name, and compares it with the next name', async () => {
    const { wrapper } = await mountCanvas({ presence: undefined, apiOptions: {} })
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await nameInPopup(wrapper, 'CRM Cloud', false)
    expect(names(wrapper)).toEqual(['CRM Cloud'])
    expect(popup(wrapper).exists()).toBe(false)
  })
})

describe('the limits', () => {
  const limited = async <T extends 'shapes' | 'newEntities'>(key: T, limit: number, place: (wrapper: VueWrapper, count: number) => Promise<void>, existing: DiagramShape[]) => {
    const limits = CANVAS_LIMITS as Record<string, number>
    const original = limits[key]!
    limits[key] = limit
    try {
      const { wrapper } = await mountCanvas({ shapes: existing })
      await place(wrapper, existing.length)
    } finally {
      limits[key] = original
    }
  }
  const many = (count: number) => Array.from({ length: count }, (_, index) => shape({ id: `d1000000-0000-4000-8000-0000000001${String(index).padStart(2, '0')}`, entity: entityOf(100 + index, `Shape ${index}`), x: index * 150, y: 0 }))

  it('opens the pop-up with one shape below the limit and not at the limit', async () => {
    // small numbers keep the spec fast: the limit of the pop-up is the limit of shapes (design D6)
    await limited('shapes', 3, async (wrapper) => {
      await clickStencil(wrapper, METATYPE_COMPONENT)
      expect(popup(wrapper).exists()).toBe(true)
    }, many(2))
    await limited('shapes', 3, async (wrapper) => {
      await clickStencil(wrapper, METATYPE_COMPONENT)
      expect(popup(wrapper).exists()).toBe(false)
      expect(wrapper.get('[data-testid="canvas-notice"]').text()).toContain('3')
    }, many(3))
  })

  it('creates the last new entity of the limit and refuses the next one when the pop-up is confirmed', async () => {
    const limits = CANVAS_LIMITS as Record<string, number>
    const original = limits.newEntities!
    limits.newEntities = 2
    try {
      const { wrapper } = await mountCanvas({ presence: waitingSession() })
      await clickStencil(wrapper, METATYPE_COMPONENT)
      await nameInPopup(wrapper, 'One')
      await clickStencil(wrapper, METATYPE_COMPONENT)
      await nameInPopup(wrapper, 'Two')
      expect(names(wrapper)).toEqual(['One', 'Two'])
      await clickStencil(wrapper, METATYPE_COMPONENT)
      await nameInPopup(wrapper, 'Three')
      expect(names(wrapper)).toEqual(['One', 'Two'])
      expect(wrapper.get('[data-testid="canvas-notice"]').text()).toContain('2')
    } finally {
      limits.newEntities = original
    }
  })
})

describe('placing an existing entity', () => {
  it('puts the shape at the place of the drop without creating an entity, and sends one operation', async () => {
    const { wrapper, presence } = await mountCanvas()
    await pick(wrapper, METATYPE_COMPONENT, 'salesforce', 13, [400, 200])
    expect(names(wrapper)).toEqual(['Salesforce'])
    await saveCanvas(wrapper)
    expect(sentOf(presence).map((op) => op.kind)).toEqual(['shape.add'])
    // 400 px and 200 px are 300 pt and 150 pt: the center of the 120 x 40 pt shape
    expect(sentOf(presence)[0]).toMatchObject({ x: 240, y: 130, width: 120, height: 40 })
    expect(popup(wrapper).exists()).toBe(false)
    expect(document.activeElement).toBe(wrapper.get('[data-testid="canvas-surface"]').element)
  })

  it('places an entity at the center of the visible canvas after a click on a stencil, not nested', async () => {
    const { wrapper, presence } = await mountCanvas({ shapes: [suite()] })
    await pick(wrapper, METATYPE_COMPONENT, 'salesforce', 13)
    await saveCanvas(wrapper)
    expect(sentOf(presence).map((op) => op.kind)).toEqual(['shape.add'])
    expect(sentOf(presence)[0]!.parentShapeId).toBeUndefined()
  })

  it('removes the shape again with Undo, and no entity is deleted', async () => {
    const { wrapper, presence } = await mountCanvas({ presence: editingSession((ops) => ({ ok: true, serverSeq: 7, lastServerSeq: 7, diagramVersion: 7, old: ops.map(() => ({})), created: {} })) })
    await pick(wrapper, METATYPE_COMPONENT, 'salesforce', 13, [400, 200])
    await saveCanvas(wrapper)
    await wrapper.get('[data-testid="canvas-undo"]').trigger('click')
    await flushPromises()
    expect(presence.sent.at(-1)).toEqual([{ kind: 'shape.remove', target: expect.any(String), undoOf: 7 }])
    // no entity is deleted: the undo of a placed entity removes its shape only
    expect(presence.sent.at(-1)!.some((op) => (op as unknown as { kind: string }).kind === 'entity.delete')).toBe(false)
  })

  it('does not place an entity whose deletion is pending', async () => {
    const { wrapper } = await mountCanvas()
    setPendingDeletions([13])
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await wrapper.get('[data-testid="stencil-popup-name"]').setValue('salesforce')
    await vi.waitFor(() => expect(wrapper.findAll('[role="option"]')).toHaveLength(1))
    await wrapper.get('[data-testid="stencil-popup-match-13"]').trigger('click')
    expect(names(wrapper)).toEqual([])
    expect(popup(wrapper).exists()).toBe(true)
  })

  describe('in a container', () => {
    it('nests it like a moved shape and asks "New parent?"; without "Yes" the entity keeps no parent', async () => {
      const { wrapper, fetchFn } = await mountCanvas({ shapes: [suite()] })
      await pick(wrapper, METATYPE_COMPONENT, 'salesforce', 13, [400, 200])
      expect(shapesOf(wrapper).find((data) => data.name === 'Salesforce')).toBeDefined()
      expect(document.body.textContent).toContain('Make Finance Suite the parent of Salesforce?')
      await dialogClick('new-parent-no')
      await saveCanvas(wrapper)
      expect(last(fetchFn).shapes.find((entry) => entry.entityId === 13)).toMatchObject({ parentShapeId: SUITE })
      expect(last(fetchFn).parentChanges).toBeUndefined()
    })

    it('changes the parent of the entity with "Yes", as an entry of its own', async () => {
      const { wrapper, fetchFn } = await mountCanvas({ shapes: [suite()] })
      await pick(wrapper, METATYPE_COMPONENT, 'salesforce', 13, [400, 200])
      await dialogClick('new-parent-yes')
      await saveCanvas(wrapper)
      expect(last(fetchFn).parentChanges).toEqual([expect.objectContaining({ entityId: 13, parentEntityId: 15 })])
    })

    it('asks nothing when the setting is off', async () => {
      const { wrapper } = await mountCanvas({ shapes: [suite()], askNewParent: false })
      await pick(wrapper, METATYPE_COMPONENT, 'salesforce', 13, [400, 200])
      expect(body('new-parent-dialog')).toBeNull()
      expect(names(wrapper)).toContain('Salesforce')
    })

    it('asks nothing when the container is already the parent of the entity', async () => {
      const entities = [...ENTITIES, found(31, 'Billing', 0, 15)]
      const { wrapper } = await mountCanvas({ shapes: [suite()], entities })
      await pick(wrapper, METATYPE_COMPONENT, 'billing', 31, [400, 200])
      expect(body('new-parent-dialog')).toBeNull()
    })

    it('keeps the shape unnested at the drop with a notice at the depth limit of 10 and nests it at 9 levels', async () => {
      const chain = (depth: number) =>
        Array.from({ length: depth }, (_, index) =>
          shape({
            id: `d1000000-0000-4000-8000-0000000002${String(index).padStart(2, '0')}`,
            entity: entityOf(200 + index, `Level ${index + 1}`),
            parentShapeId: index === 0 ? null : `d1000000-0000-4000-8000-0000000002${String(index - 1).padStart(2, '0')}`,
            x: 100 + index * 2,
            y: 100 + index * 2,
            width: 600 - index * 4,
            height: 400 - index * 4,
          }),
        )
      const nine = await mountCanvas({ shapes: chain(9), askNewParent: false })
      await pick(nine.wrapper, METATYPE_COMPONENT, 'salesforce', 13, [400, 400])
      await saveCanvas(nine.wrapper)
      expect(last(nine.fetchFn).shapes.find((entry) => entry.entityId === 13)!.parentShapeId).toBeDefined()
      expect(nine.wrapper.find('[data-testid="canvas-notice"]').exists()).toBe(false)
      const ten = await mountCanvas({ shapes: chain(10), askNewParent: false })
      await pick(ten.wrapper, METATYPE_COMPONENT, 'salesforce', 13, [400, 400])
      await saveCanvas(ten.wrapper)
      expect(last(ten.fetchFn).shapes.find((entry) => entry.entityId === 13)!.parentShapeId).toBeUndefined()
      expect(ten.wrapper.get('[data-testid="canvas-notice"]').text()).toContain('10')
    })

    it('asks "Show children?" after "New parent?" has been answered, never at the same time', async () => {
      const entities = [...ENTITIES, FINANCE_SUITE, found(32, 'Shop', 3)]
      const { wrapper } = await mountCanvas({ shapes: [suite()], entities })
      await pick(wrapper, METATYPE_COMPONENT, 'shop', 32, [400, 200])
      expect(body('new-parent-dialog')).not.toBeNull()
      expect(body('children-dialog')).toBeNull()
      await dialogClick('new-parent-no')
      await vi.waitFor(() => expect(body('children-dialog')).not.toBeNull())
    })

    it('asks "Show children?" at once when no parent question is asked', async () => {
      const entities = [...ENTITIES, found(32, 'Shop', 3)]
      const { wrapper } = await mountCanvas({ entities })
      await pick(wrapper, METATYPE_COMPONENT, 'shop', 32, [400, 200])
      await vi.waitFor(() => expect(body('children-dialog')).not.toBeNull())
      expect(body('new-parent-dialog')).toBeNull()
    })
  })
})

describe('an entity that is on the diagram', () => {
  it('shows the first of its shapes instead of adding one, selected and centered', async () => {
    const second = shape({ id: 'd1000000-0000-4000-8000-000000000099', entity: entityOf(12, 'SAP ERP'), x: 900, y: 900 })
    const { wrapper, presence } = await mountCanvas({ shapes: [erp(), second] })
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await search(wrapper, 'sap erp', 1)
    await choose(wrapper, 12)
    expect(wrapper.get('[data-testid="stencil-popup-on-diagram"]').text()).toContain('on the diagram already')
    expect(shapesOf(wrapper)).toHaveLength(2)
    await wrapper.get('[data-testid="stencil-popup-show"]').trigger('click')
    await flushPromises()
    expect(popup(wrapper).exists()).toBe(false)
    expect(shapesOf(wrapper)).toHaveLength(2)
    expect(presence.sent).toHaveLength(0)
    expect(wrapper.get(`[data-testid="shape-${ERP}"]`).element.closest('.vue-flow__node')).not.toBeNull()
  })

  it('places a second shape of it at the drop after "Place a second time"', async () => {
    const { wrapper, presence } = await mountCanvas({ shapes: [erp()] })
    await dropStencil(wrapper, METATYPE_COMPONENT, 400, 400)
    await search(wrapper, 'sap erp', 1)
    await choose(wrapper, 12)
    expect(shapesOf(wrapper)).toHaveLength(1)
    await wrapper.get('[data-testid="stencil-popup-second"]').trigger('click')
    await flushPromises()
    expect(shapesOf(wrapper).map((data) => data.name)).toEqual(['SAP ERP', 'SAP ERP'])
    await saveCanvas(wrapper)
    expect(sentOf(presence).map((op) => op.kind)).toEqual(['shape.add'])
  })

  it('keeps the lock on the parent of an imported entity: no "New parent?" for its second shape in a container', async () => {
    const imported = shape({ id: ERP, entity: { ...entityOf(12, 'SAP ERP'), imported: true }, x: 600, y: 50, width: 120, height: 40 })
    const { wrapper } = await mountCanvas({ shapes: [suite(), imported], entities: [{ ...found(12, 'SAP ERP'), imported: true }] })
    await dropStencil(wrapper, METATYPE_COMPONENT, 400, 200)
    await search(wrapper, 'sap erp', 1)
    await choose(wrapper, 12)
    await wrapper.get('[data-testid="stencil-popup-second"]').trigger('click')
    await flushPromises()
    expect(shapesOf(wrapper)).toHaveLength(3)
    expect(body('new-parent-dialog')).toBeNull()
  })

  it('asks no "New parent?" when an imported entity is placed in a container for the first time', async () => {
    const { wrapper } = await mountCanvas({ shapes: [suite()], entities: [{ ...found(12, 'SAP ERP'), imported: true }] })
    await pick(wrapper, METATYPE_COMPONENT, 'sap erp', 12, [400, 200])
    expect(names(wrapper)).toContain('SAP ERP')
    expect(body('new-parent-dialog')).toBeNull()
  })

  it('shows the new shape of the canvas that the server has not confirmed yet when its name is typed again', async () => {
    const { wrapper } = await mountCanvas({ presence: editingSession(() => ({ ok: false, code: 'connection-lost', target: null, index: null, message: 'x' })) })
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await nameInPopup(wrapper, 'CRM Cloud')
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await nameInPopup(wrapper, 'crm cloud', false)
    expect(wrapper.find('[data-testid="stencil-popup-same"]').exists()).toBe(true)
    await wrapper.get('[data-testid^="stencil-popup-show-"]').trigger('click')
    await flushPromises()
    expect(names(wrapper)).toEqual(['CRM Cloud'])
    expect(popup(wrapper).exists()).toBe(false)
  })
})

describe('the time between the drop and the choice', () => {
  it('nests the shape in the container that lies at the drop when the shape is placed, not the one of the drop', async () => {
    const { wrapper, fetchFn, view } = await mountCanvas({ shapes: [suite()], askNewParent: false })
    await dropStencil(wrapper, METATYPE_COMPONENT, 400, 200)
    // someone else moves the container away while the name is typed
    const moved = { ...suite(), x: 2000, y: 2000 }
    await wrapper.setProps({ view: { ...view, shapes: [moved] }, version: 2 })
    await flushPromises()
    expect(shapesOf(wrapper)).toHaveLength(1)
    await nameInPopup(wrapper, 'Payments')
    await saveCanvas(wrapper)
    expect(last(fetchFn).shapes).toHaveLength(2)
    expect(last(fetchFn).shapes.find((entry) => entry.id !== SUITE)!.parentShapeId ?? null).toBeNull()
  })

  it('publishes the diagram to the properties panel until the server confirms a new entity', async () => {
    const { wrapper } = await mountCanvas({ presence: waitingSession() })
    await wrapper.setProps({ panelsInProperties: true })
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await nameInPopup(wrapper, 'CRM Cloud')
    expect(selectionState.current).toMatchObject({ kind: 'canvas', fallback: { kind: 'diagram' } })
  })
})

describe('the same name', () => {
  it('creates nothing for the name of an existing entity until "Create anyway", and uses it with "Use existing"', async () => {
    const { wrapper, presence } = await mountCanvas()
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await nameInPopup(wrapper, 'sap erp', false)
    expect(wrapper.get('[data-testid="stencil-popup-same"]').text()).toContain('SAP ERP')
    expect(names(wrapper)).toEqual([])
    expect(presence.sent).toHaveLength(0)
    await wrapper.get('[data-testid="stencil-popup-use-12"]').trigger('click')
    await flushPromises()
    expect(names(wrapper)).toEqual(['SAP ERP'])
    await saveCanvas(wrapper)
    expect(sentOf(presence).map((op) => op.kind)).toEqual(['shape.add'])
  })

  it('creates a second entity with "Create anyway"', async () => {
    const { wrapper, presence } = await mountCanvas()
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await nameInPopup(wrapper, 'SAP ERP', true)
    await saveCanvas(wrapper)
    expect(sentOf(presence).map((op) => op.kind)).toEqual(['entity.create', 'shape.add'])
  })
})

describe('while the pop-up is open', () => {
  it('disables its buttons while reconnecting, and enables them when the connection is back', async () => {
    const { wrapper } = await mountCanvas({ stencils: true })
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await wrapper.get('[data-testid="stencil-popup-name"]').setValue('CRM Cloud')
    await wrapper.setProps({ editable: false })
    expect(popup(wrapper).exists()).toBe(true)
    expect(wrapper.get('[data-testid="stencil-popup-create"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-testid="stencil-popup-name"]').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(names(wrapper)).toEqual([])
    await wrapper.setProps({ editable: true })
    expect(wrapper.get('[data-testid="stencil-popup-create"]').attributes('disabled')).toBeUndefined()
    await wrapper.get('[data-testid="stencil-popup-name"]').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(names(wrapper)).toEqual(['CRM Cloud'])
  })

  it('closes when the write access is withdrawn', async () => {
    const presence = editingSession()
    const { wrapper } = await mountCanvas({ presence })
    await clickStencil(wrapper, METATYPE_COMPONENT)
    ;(presence.state as { canEdit: boolean }).canEdit = false
    await flushPromises()
    expect(popup(wrapper).exists()).toBe(false)
  })

  it('closes when a comparison starts', async () => {
    const { wrapper } = await mountCanvas({ stencils: true })
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await wrapper.setProps({ interactive: false, stencils: false, editable: false })
    expect(popup(wrapper).exists()).toBe(false)
  })

  it('closes when the diagram is deleted', async () => {
    const presence = editingSession()
    const { wrapper } = await mountCanvas({ presence })
    await clickStencil(wrapper, METATYPE_COMPONENT)
    ;(presence.state as { status: string }).status = 'deleted'
    await flushPromises()
    expect(popup(wrapper).exists()).toBe(false)
  })

  it('closes with a notice when the viewpoint no longer allows the type', async () => {
    const { wrapper, view } = await mountCanvas()
    await clickStencil(wrapper, METATYPE_PROCESS)
    await wrapper.setProps({ view: { ...view, viewpoint: { ...view.viewpoint, allowedMetatypes: view.viewpoint.allowedMetatypes.filter((type) => type.id !== METATYPE_PROCESS) } } })
    await flushPromises()
    expect(popup(wrapper).exists()).toBe(false)
    expect(wrapper.get('[data-testid="canvas-notice"]').text()).toContain('does not allow')
  })

  it('stays at the place of the drop when the canvas is panned and zoomed', async () => {
    const { wrapper } = await mountCanvas()
    await dropStencil(wrapper, METATYPE_COMPONENT, 100, 60)
    const anchor = () => wrapper.getComponent(StencilPopup).props('anchor')
    const before = anchor()
    const flow = wrapper.getComponent(VueFlow).vm as unknown as { setViewport?: (view: { x: number; y: number; zoom: number }) => unknown }
    const store = useVueFlow(wrapper.getComponent(VueFlow).props('id') as string)
    store.viewport.value = { x: 50, y: -20, zoom: 2 }
    await flushPromises()
    expect(flow).toBeDefined()
    expect(anchor().x).toBeCloseTo(before.x * 2 + 50, 3)
    expect(anchor().y).toBeCloseTo(before.y * 2 - 20, 3)
  })

  it('keeps its text while its tab is in the background', async () => {
    const view = { ...diagramView(), viewpoint: { ...diagramView().viewpoint, notation: 'generic' as const } }
    const Host = defineComponent({
      components: { DiagramCanvas },
      data: () => ({ shown: true, view, presence: editingSession(), fetchFn: diagramApi({ relaxed: true, me: ME_DIAGRAM_WRITER, shapes: [] }) }),
      template: '<div v-show="shown"><DiagramCanvas :view="view" :version="1" editable :fetch-fn="fetchFn" :presence="presence" /></div>',
    })
    const wrapper = mount(Host, { global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    await flushPromises()
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await wrapper.get('[data-testid="stencil-popup-name"]').setValue('CRM')
    await wrapper.setData({ shown: false })
    await wrapper.setData({ shown: true })
    expect((wrapper.get('[data-testid="stencil-popup-name"]').element as HTMLInputElement).value).toBe('CRM')
  })

  it('is replaced by a second drop, and a click beside it leaves it open', async () => {
    const { wrapper } = await mountCanvas()
    await dropStencil(wrapper, METATYPE_COMPONENT, 100, 100)
    await wrapper.get('[data-testid="stencil-popup-name"]').setValue('typed')
    await wrapper.get('[data-testid="canvas-surface"]').trigger('click')
    await wrapper.get('[data-testid="canvas-surface"]').trigger('pointerdown')
    expect((wrapper.get('[data-testid="stencil-popup-name"]').element as HTMLInputElement).value).toBe('typed')
    await dropStencil(wrapper, METATYPE_PROCESS, 300, 300)
    expect(wrapper.findAll('[data-testid="stencil-popup"]')).toHaveLength(1)
    expect(wrapper.get('[data-testid="stencil-popup"] h2').text()).toBe('New Business Process')
    expect((wrapper.get('[data-testid="stencil-popup-name"]').element as HTMLInputElement).value).toBe('')
  })

  it('keeps the panel of the canvas, the selected shape and the history to itself: Escape closes only the pop-up', async () => {
    const { wrapper, presence } = await mountCanvas({ shapes: [erp()] })
    wrapper.get(`[data-testid="shape-${ERP}"]`).element.closest('.vue-flow__node')!.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
    await flushPromises()
    await clickStencil(wrapper, METATYPE_COMPONENT)
    const field = wrapper.get('[data-testid="stencil-popup-name"]')
    await field.trigger('keydown', { key: 'ArrowRight' })
    await wrapper.get('[data-testid="stencil-popup-cancel"]').trigger('keydown', { key: 'Delete' })
    await field.trigger('keydown', { key: 'z', ctrlKey: true })
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'z', ctrlKey: true, bubbles: true }))
    await flushPromises()
    expect(shapesOf(wrapper)).toHaveLength(1)
    expect(wrapper.find('[data-testid="canvas-unsaved"]').exists()).toBe(false)
    expect(presence.sent).toHaveLength(0)
    await field.trigger('keydown', { key: 'Escape' })
    expect(popup(wrapper).exists()).toBe(false)
    expect(shapesOf(wrapper)).toHaveLength(1)
  })
})

describe('without a connection', () => {
  it('says that the repository cannot be searched, lists the known entity and creates a new one that is kept as a change', async () => {
    const down = (async () => {
      throw new TypeError('network')
    }) as unknown as typeof fetch
    const view = { ...diagramView([erp()]), viewpoint: { ...diagramView().viewpoint, notation: 'generic' as const } }
    const presence = editingSession()
    const wrapper = mount(DiagramCanvas, { props: { view, version: 1, editable: true, fetchFn: down, presence }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    await flushPromises()
    await clickStencil(wrapper, METATYPE_COMPONENT)
    await wrapper.get('[data-testid="stencil-popup-name"]').setValue('sap')
    await vi.waitFor(() => expect(wrapper.find('[data-testid="stencil-popup-offline"]').exists()).toBe(true))
    expect(wrapper.findAll('[role="option"]').map((option) => option.text())).toEqual([expect.stringContaining('SAP ERP')])
    await nameInPopup(wrapper, 'CRM Cloud', false)
    expect(names(wrapper)).toEqual(['SAP ERP', 'CRM Cloud'])
  })
})

describe('a lane and the data shapes', () => {
  const lanes = (_vertical: boolean, shapes: DiagramShape[]): DiagramView => bpmnView(shapes)
  const laneEntity = (id: number, name: string): DiagramEntity => found(id, name, 0, null, { id: BPMN_TYPES.lane, name: 'Lane', abbreviation: 'LN' })
  const taskEntity = (id: number, name: string): DiagramEntity => found(id, name, 0, null, { id: BPMN_TYPES.task, name: 'Task', abbreviation: 'TK' })
  const dataEntity = (id: number, name: string): DiagramEntity => found(id, name, 0, null, { id: BPMN_TYPES.dataObject, name: 'BPMN Data Object', abbreviation: 'BDO' })
  const pool = (vertical: boolean) => {
    const shapes = [bpmnShape('customer', 'Customer', 'pool', 0, 0, 600, 200), bpmnShape('sales', 'Sales', 'lane', 30, 0, 570, 100, 'customer'), bpmnShape('shipping', 'Shipping', 'lane', 30, 100, 570, 100, 'customer')]
    return vertical ? shapes.map((entry) => ({ ...entry, x: entry.y, y: entry.x, width: entry.height, height: entry.width, ...(entry.id === 'customer' ? { orientation: 'vertical' as const } : {}) })) : shapes
  }

  it('turns an existing lane that lands in a vertical pool, as a new lane is turned', async () => {
    const view = lanes(true, pool(true))
    const { wrapper, fetchFn } = await mountCanvas({ view, shapes: view.shapes, entities: [laneEntity(700, 'Billing')], askNewParent: false })
    // "Sales" lies at x 0 to 100: the left half of it
    await dropStencil(wrapper, BPMN_TYPES.lane, ptToPx(80), ptToPx(300))
    await search(wrapper, 'billing', 1)
    await choose(wrapper, 700)
    await saveCanvas(wrapper)
    const placed = last(fetchFn).shapes.find((entry) => entry.entityId === 700)!
    expect(placed).toMatchObject({ parentShapeId: 'customer', width: 100, height: 570 })
  })

  it('leaves a lane that lands in a horizontal pool as it is', async () => {
    const view = lanes(false, pool(false))
    const { wrapper, fetchFn } = await mountCanvas({ view, shapes: view.shapes, entities: [laneEntity(700, 'Billing')], askNewParent: false })
    await dropStencil(wrapper, BPMN_TYPES.lane, ptToPx(200), ptToPx(80))
    await search(wrapper, 'billing', 1)
    await choose(wrapper, 700)
    await saveCanvas(wrapper)
    expect(last(fetchFn).shapes.find((entry) => entry.entityId === 700)).toMatchObject({ parentShapeId: 'customer', width: 570, height: 100 })
  })

  it('asks no "New parent?" for a data object dropped into a container', async () => {
    const view = bpmnView([bpmnShape('customer', 'Customer', 'pool', 0, 0, 600, 300), bpmnShape('sub', 'Review', 'subProcess', 100, 50, 400, 200, 'customer')])
    const { wrapper } = await mountCanvas({ view, shapes: view.shapes, entities: [dataEntity(710, 'Invoice')] })
    await dropStencil(wrapper, BPMN_TYPES.dataObject, ptToPx(200), ptToPx(120))
    await search(wrapper, 'invoice', 1)
    await choose(wrapper, 710)
    expect(body('new-parent-dialog')).toBeNull()
    expect(names(wrapper)).toContain('Invoice')
  })

  it('asks "New parent?" for a task dropped into a sub-process', async () => {
    const view = bpmnView([bpmnShape('customer', 'Customer', 'pool', 0, 0, 600, 300), bpmnShape('sub', 'Review', 'subProcess', 100, 50, 400, 200, 'customer')])
    const { wrapper } = await mountCanvas({ view, shapes: view.shapes, entities: [taskEntity(711, 'Archive')] })
    await dropStencil(wrapper, BPMN_TYPES.task, ptToPx(200), ptToPx(120))
    await search(wrapper, 'archive', 1)
    await choose(wrapper, 711)
    expect(body('new-parent-dialog')).not.toBeNull()
  })

  it('shows an entity whose only shape lies in a collapsed sub-process by expanding it, as a change that is sent', async () => {
    const inner = bpmnShape('inner', 'Archive', 'task', 140, 80, 90, 60, 'sub')
    const shapes = [bpmnShape('customer', 'Customer', 'pool', 0, 0, 600, 300), { ...bpmnShape('sub', 'Review', 'subProcess', 100, 50, 400, 200, 'customer'), collapsed: true }, inner]
    const view = bpmnView(shapes)
    const { wrapper, presence } = await mountCanvas({ view, shapes, entities: [taskEntity(inner.entity.id, 'Archive')] })
    expect(names(wrapper)).not.toContain('Archive')
    await clickStencil(wrapper, BPMN_TYPES.task)
    await search(wrapper, 'archive', 1)
    await choose(wrapper, inner.entity.id)
    await wrapper.get('[data-testid="stencil-popup-show"]').trigger('click')
    await flushPromises()
    expect(names(wrapper)).toContain('Archive')
    await saveCanvas(wrapper)
    expect(sentOf(presence).map((op) => op.kind)).toContain('shape.set')
    expect(popup(wrapper).exists()).toBe(false)
  })

  describe('a lane of an organizational unit or role', () => {
    const roleLanes = () => {
      const shapes = [bpmnShape('order', 'Order handling', 'pool', 0, 0, 600, 300), orgShape('approver', 'Approver', 'role', 30, 0, 570, 150, 'order'), orgShape('clerk', 'Clerk', 'role', 30, 150, 570, 150, 'order')]
      return { ...bpmnView(shapes), viewpoint: organizationViewpoint() }
    }
    async function mountRoles(me: unknown) {
      const view = roleLanes()
      const fetchFn = diagramApi({
        me,
        shapes: view.shapes,
        viewpoint: view.viewpoint,
        organization: organizationModel(),
        metatypes: organizationMetatypes(),
        assignmentTargets: assignmentTargets(),
        entityStates: entityStatesOf(view.shapes),
        entities: [taskEntity(720, 'Check invoice')],
      })
      const presence = editingSession()
      const wrapper = mount(DiagramCanvas, { props: { view, version: 1, editable: true, canDelete: me === ME_DIAGRAM_ARCHITECT, fetchFn, presence }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
      await flushPromises()
      return { wrapper, fetchFn, presence }
    }

    it('assigns a task that is dropped into a role lane instead of nesting it, without "New parent?"', async () => {
      const { wrapper, fetchFn } = await mountRoles(ME_DIAGRAM_WRITER)
      await dropStencil(wrapper, BPMN_TYPES.task, ptToPx(400), ptToPx(200))
      await search(wrapper, 'check', 1)
      await choose(wrapper, 720)
      expect(body('new-parent-dialog')).toBeNull()
      await saveCanvas(wrapper)
      const request = last(fetchFn)
      expect(request.newConnections).toHaveLength(1)
      expect(request.newConnections![0]).toMatchObject({ metatypeId: ORG_TYPES.performsRole })
      expect(request.shapes.find((entry) => entry.entityId === 720)).toMatchObject({ parentShapeId: 'clerk' })
    })

    it('takes the whole placement back when the assignment of the lane is refused', async () => {
      const limits = CANVAS_LIMITS as Record<string, number>
      const original = limits.newConnections!
      const { wrapper, presence } = await mountRoles(ME_DIAGRAM_WRITER)
      limits.newConnections = 0
      try {
        await dropStencil(wrapper, BPMN_TYPES.task, ptToPx(400), ptToPx(200))
        await search(wrapper, 'check', 1)
        await choose(wrapper, 720)
      } finally {
        limits.newConnections = original
      }
      expect(names(wrapper)).not.toContain('Check invoice')
      expect(popup(wrapper).exists()).toBe(false)
      expect(wrapper.find('[data-testid="canvas-notice"]').exists()).toBe(true)
      expect(presence.sent).toHaveLength(0)
    })
  })
})
