import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import { session } from '../../../shared/state/session'
import { diagramApi, diagramView, METATYPE_PROCESS, ME_DIAGRAM_WRITER, PROP_OWNER, saveCanvas, shape } from '../../../test/diagrams'
import { editingSession, presenceOf } from '../../../test/collaboration'
import { PAGE_ACTIVE, PAGE_IN_VIEW } from '../../../shared/workspace/tabContext'
import { testRouter } from '../../../test/router'
import type { AppliedOperation, SubmitResult, WireOperation } from '../collab/session'
import DiagramCanvas from './DiagramCanvas.vue'

// spec diagram/diagram-co-editing "Canvas" and "Undo" (US-162, design D9, D11, D13 of us-162-diagram-co-editing): the changes of
// the canvas are operations of the session, "Undo" takes back the last own gesture, remote changes show on the canvas.

const SHAPE = 'd1000000-0000-4000-8000-000000000001'
const APPROVAL = 'd1000000-0000-4000-8000-000000000003'
const mounted: VueWrapper[] = []

const approval = () => shape({ id: APPROVAL, entity: { id: 14, name: 'Invoice Approval', metatypeId: METATYPE_PROCESS, childCount: 0, parentEntityId: null, imported: false }, x: 150, y: 150, missingMandatory: ['Process Owner'] })

async function mountCanvas(options: { presence?: ReturnType<typeof editingSession>; answer?: Parameters<typeof editingSession>[0]; shapes?: ReturnType<typeof shape>[]; fetchFn?: typeof fetch; relaxed?: boolean; provide?: Record<symbol, unknown> } = {}) {
  const shapes = options.shapes ?? [shape()]
  const api = diagramApi({ relaxed: options.relaxed ?? true, me: ME_DIAGRAM_WRITER, shapes })
  const fetchFn = options.fetchFn ?? api
  const view = diagramView(shapes)
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable: true, fetchFn, presence: options.presence ?? editingSession(options.answer) },
    global: { plugins: [ui, testRouter()], provide: options.provide ?? {} },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api }
}

async function selectShape(wrapper: VueWrapper, id: string) {
  wrapper.get(`[data-testid="shape-${id}"]`).element.closest('.vue-flow__node')!.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
  await flushPromises()
}

async function press(wrapper: VueWrapper, key: string) {
  await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key })
}

/** One accepted message that remembers the old x of the move, as the server's acknowledgement does. */
const withOld = (ops: WireOperation[]): SubmitResult => ({ ok: true, serverSeq: 7, lastServerSeq: 7, diagramVersion: 7, old: ops.map(() => ({ x: 100 })), created: {} })

const undoButton = (wrapper: VueWrapper) => wrapper.get('[data-testid="canvas-undo"]')

describe('DiagramCanvas editing', () => {
  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
    session.me = undefined
    session.loaded = false
  })

  describe('undo', () => {
    it('is disabled without an own change, then sends the inverse of the last gesture with undoOf and is disabled again', async () => {
      const { wrapper } = await mountCanvas({ answer: (ops) => (ops.length === 1 && (ops[0] as unknown as { undoOf?: number }).undoOf === undefined ? withOld(ops) : undefined) })
      expect(undoButton(wrapper).attributes('disabled')).toBeDefined()
      expect(undoButton(wrapper).text()).toBe('Undo')
      expect(undoButton(wrapper).attributes('title')).toMatch(/Undo \((Ctrl\+Z|⌘Z)\)/)
      await selectShape(wrapper, SHAPE)
      await press(wrapper, 'ArrowRight')
      await saveCanvas(wrapper)
      expect(undoButton(wrapper).attributes('disabled')).toBeUndefined()
      await undoButton(wrapper).trigger('click')
      await flushPromises()
      expect(presenceOf(wrapper).sent.at(-1)).toEqual([{ kind: 'shape.set', target: SHAPE, x: 100, undoOf: 7 }])
      expect(undoButton(wrapper).attributes('disabled')).toBeDefined()
    })

    it.each([
      ['Ctrl+Z', { ctrlKey: true }],
      ['Cmd+Z', { metaKey: true }],
    ])('undoes with %s', async (_name, modifier) => {
      const { wrapper } = await mountCanvas({ answer: (ops) => ((ops[0] as unknown as { undoOf?: number }).undoOf === undefined ? withOld(ops) : undefined) })
      await selectShape(wrapper, SHAPE)
      await press(wrapper, 'ArrowRight')
      await saveCanvas(wrapper)
      document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'z', bubbles: true, cancelable: true, ...modifier }))
      await flushPromises()
      expect(presenceOf(wrapper).sent).toHaveLength(2)
    })

    // spec platform/work-area-tabs "A tab in the background is quiet" (US-173, design D5 and D7)
    it.each([
      ['in the background', false, false],
      ['in view on the side that is not active', true, false],
      ['in view on the active side', true, true],
    ])('a canvas %s undoes with Ctrl+Z: %s, %s', async (_name, shown, active) => {
      const inView = ref(true)
      const isActive = ref(true)
      const { wrapper } = await mountCanvas({
        answer: (ops) => ((ops[0] as unknown as { undoOf?: number }).undoOf === undefined ? withOld(ops) : undefined),
        provide: { [PAGE_IN_VIEW as symbol]: inView, [PAGE_ACTIVE as symbol]: isActive },
      })
      await selectShape(wrapper, SHAPE)
      await press(wrapper, 'ArrowRight')
      await saveCanvas(wrapper)
      inView.value = shown
      isActive.value = active
      await flushPromises()
      const event = new KeyboardEvent('keydown', { key: 'z', ctrlKey: true, bubbles: true, cancelable: true })
      document.body.dispatchEvent(event)
      await flushPromises()
      expect(presenceOf(wrapper).sent).toHaveLength(active ? 2 : 1)
      // the key is not taken from the page that is active
      expect(event.defaultPrevented).toBe(active)
    })

    it('closes its menu when its page leaves the view', async () => {
      const inView = ref(true)
      const { wrapper } = await mountCanvas({ provide: { [PAGE_IN_VIEW as symbol]: inView } })
      await selectShape(wrapper, SHAPE)
      await press(wrapper, 'ContextMenu')
      const menu = () => document.querySelector('[data-testid="canvas-menu"]')
      expect(menu()).not.toBeNull()
      inView.value = false
      await flushPromises()
      expect(menu()).toBeNull()
    })

    it('leaves Ctrl+Z to a text field that has the focus, and ignores Z without Ctrl or Cmd and with Shift', async () => {
      const { wrapper } = await mountCanvas({ answer: (ops) => ((ops[0] as unknown as { undoOf?: number }).undoOf === undefined ? withOld(ops) : undefined) })
      await selectShape(wrapper, SHAPE)
      await press(wrapper, 'ArrowRight')
      await saveCanvas(wrapper)
      const input = document.createElement('input')
      document.body.appendChild(input)
      input.dispatchEvent(new KeyboardEvent('keydown', { key: 'z', ctrlKey: true, bubbles: true, cancelable: true }))
      document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'z', bubbles: true }))
      document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'z', ctrlKey: true, shiftKey: true, bubbles: true }))
      await flushPromises()
      expect(presenceOf(wrapper).sent).toHaveLength(1)
    })

    it('says who changed it when the server refuses the undo, and drops the entry', async () => {
      const { wrapper } = await mountCanvas({
        answer: (ops) => ((ops[0] as unknown as { undoOf?: number }).undoOf === undefined ? withOld(ops) : { ok: false, code: 'undo-superseded', target: SHAPE, index: 0, message: 'x', person: 'Kurt' }),
      })
      await selectShape(wrapper, SHAPE)
      await press(wrapper, 'ArrowRight')
      await saveCanvas(wrapper)
      await undoButton(wrapper).trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-testid="canvas-notice"]').text()).toBe('Not undone: Kurt changed it since.')
      expect(undoButton(wrapper).attributes('disabled')).toBeDefined()
    })

    it('undoes the creation of an own entity by deleting it again', async () => {
      const session = editingSession((ops) => {
        const create = ops.find((op) => (op as unknown as { kind: string }).kind === 'entity.create') as unknown as { newEntityKey: string } | undefined
        return create ? { ok: true, serverSeq: 3, lastServerSeq: 4, diagramVersion: 4, old: ops.map(() => ({})), created: { [create.newEntityKey]: 901 } } : undefined
      })
      const shapes = [shape()]
      const view = diagramView(shapes)
      const wrapper = mount(DiagramCanvas, {
        props: { view, version: 1, editable: true, fetchFn: diagramApi({ relaxed: true, me: ME_DIAGRAM_WRITER, shapes }), presence: session },
        global: { plugins: [ui, testRouter()] },
        attachTo: document.body,
      })
      mounted.push(wrapper)
      await flushPromises()
      await wrapper.get(`[data-testid="palette-${METATYPE_PROCESS}"]`).trigger('click')
      await wrapper.get('[data-testid="shape-name-input"]').setValue('Order Entry')
      await wrapper.get('[data-testid="shape-name-input"]').trigger('keydown', { key: 'Enter' })
      await saveCanvas(wrapper)
      await undoButton(wrapper).trigger('click')
      await flushPromises()
      expect(session.sent.at(-1)).toEqual([
        { kind: 'shape.remove', target: expect.any(String), undoOf: 4 },
        { kind: 'entity.delete', target: '901', undoOf: 3 },
      ])
    })
  })

  describe('changes of others', () => {
    const author = { participantId: 'p-michael', personId: 2, displayName: 'Michael Meier' }
    const applied = (op: Record<string, unknown>, serverSeq = 5): AppliedOperation => ({ serverSeq, diagramVersion: serverSeq, author, op })

    it('shows a moved shape with a short outline of the author and sends nothing back', async () => {
      const { wrapper } = await mountCanvas()
      presenceOf(wrapper).handlers.applied?.(applied({ kind: 'shape.set', target: SHAPE, x: 300 }))
      await flushPromises()
      expect(wrapper.get(`[data-testid="shape-${SHAPE}"]`).attributes('data-remote-change')).toBe('true')
      await saveCanvas(wrapper)
      expect(presenceOf(wrapper).sent).toEqual([])
    })

    it('shows a renamed entity and removes a shape another person removed', async () => {
      const second = shape({ id: 'd1000000-0000-4000-8000-000000000002', entity: { id: 13, name: 'Salesforce', metatypeId: 'c1000000-0000-4000-8000-000000000001', childCount: 0, parentEntityId: null, imported: false }, x: 300 })
      const { wrapper } = await mountCanvas({ shapes: [shape(), second] })
      presenceOf(wrapper).handlers.applied?.(applied({ kind: 'entity.set', target: '12', attribute: 'name', value: 'SAP S/4' }))
      await flushPromises()
      expect(wrapper.get(`[data-testid="shape-${SHAPE}"]`).text()).toContain('SAP S/4')
      presenceOf(wrapper).handlers.applied?.(applied({ kind: 'shape.remove', target: second.id }, 6))
      await flushPromises()
      expect(wrapper.find(`[data-testid="shape-${second.id}"]`).exists()).toBe(false)
      expect(presenceOf(wrapper).sent).toEqual([])
    })

    it('reads the view again when the server asks for it', async () => {
      const { wrapper } = await mountCanvas()
      presenceOf(wrapper).handlers.resync?.()
      expect(wrapper.emitted('reload')).toHaveLength(1)
    })

    it('does not overwrite an own change of the same attribute that is not confirmed yet', async () => {
      let release: (() => void) | undefined
      const presence = editingSession()
      const accept = presence.submit
      presence.submit = (ops) => new Promise((resolve) => (release = () => resolve(accept(ops))))
      const { wrapper } = await mountCanvas({ presence })
      await selectShape(wrapper, SHAPE)
      await press(wrapper, 'ArrowRight')
      await vi.waitFor(() => expect(release).toBeDefined())
      // another person moves the shape meanwhile: the own position stays until the server has answered
      presence.handlers.applied?.(applied({ kind: 'shape.set', target: SHAPE, x: 400 }))
      await flushPromises()
      release!()
      await flushPromises()
      expect(presence.sent.at(-1)).toEqual([{ kind: 'shape.set', target: SHAPE, x: 101 }])
    })
  })

  describe('values larger than a frame', () => {
    const upload = (): { fetchFn: typeof fetch; uploads: unknown[] } => {
      const uploads: unknown[] = []
      const api = diagramApi({ relaxed: false, me: ME_DIAGRAM_WRITER, shapes: [shape(), approval()] })
      const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
        if (String(input).endsWith('/collaboration/values')) {
          uploads.push(JSON.parse(String(init?.body)))
          return new Response(JSON.stringify({ token: 'token-1', expiresAt: '2026-12-17T10:00:00Z' }), { status: 201, headers: { 'Content-Type': 'application/json' } })
        }
        return api(input, init)
      }) as typeof fetch
      return { fetchFn, uploads }
    }

    // 16,384 bytes UTF-8 are sent inline, one byte more is uploaded and sent as a valueRef (design D13)
    it.each([
      ['16,384 bytes', 'a'.repeat(16_384), false],
      ['16,385 bytes', 'a'.repeat(16_385), true],
      ['8,192 two-byte characters (16,384 bytes)', 'ä'.repeat(8_192), false],
      ['8,193 two-byte characters (16,386 bytes)', 'ä'.repeat(8_193), true],
    ])('sends %s %s', async (_name, text, uploaded) => {
      const { fetchFn, uploads } = upload()
      const { wrapper } = await mountCanvas({ shapes: [shape(), approval()], fetchFn, relaxed: false })
      await selectShape(wrapper, APPROVAL)
      await vi.waitFor(() => expect(wrapper.find('[data-testid="details-field-Process Owner"]').exists()).toBe(true))
      wrapper.get('[data-testid="details-field-Process Owner"]').findComponent({ name: 'PropertyInput' }).vm.$emit('update:modelValue', text)
      await saveCanvas(wrapper)
      const op = presenceOf(wrapper).sent.at(-1)![0] as unknown as Record<string, unknown>
      expect(op).toMatchObject({ kind: 'entity.set', target: '14', attribute: `value:${PROP_OWNER}` })
      if (uploaded) {
        expect(op.valueRef).toBe('token-1')
        expect(op).not.toHaveProperty('value')
        expect(uploads).toEqual([{ entityId: 14, propertyDefId: PROP_OWNER, value: text }])
      } else {
        expect(op.value).toBe(text)
        expect(uploads).toEqual([])
      }
    })
  })
})
