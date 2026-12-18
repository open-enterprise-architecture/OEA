import ui from '@nuxt/ui/vue-plugin'
import { VueFlow } from '@vue-flow/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { diagramApi, diagramView, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, shape } from '../../../test/diagrams'
import { editingSession, PEOPLE } from '../../../test/collaboration'
import { testRouter } from '../../../test/router'
import type { DiagramNote, DiagramShape } from '../api/diagramView'
import type { AppliedOperation, SubmitResult } from '../collab/session'
import DiagramCanvas from './DiagramCanvas.vue'

// spec diagram/diagram-notes "Notes on the canvas", "Visual links of notes" and "Log, versions, undo and offline of notes"
// (US-165; design D1 and D7 of us-165-diagram-notes-and-threads)
const A = 'd1000000-0000-4000-8000-000000000001'
const NOTE = 'e1000000-0000-4000-8000-000000000001'
const MICHAEL = PEOPLE[1]!
const AUTHOR = { participantId: MICHAEL.participantId, personId: 2, displayName: 'Michael Meier' }
const mounted: VueWrapper[] = []
const actor = { id: 1, name: 'Kurt' }

const entity = (id: number, name: string) => ({ id, name, metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false })
const shapes = (): DiagramShape[] => [shape({ id: A, entity: entity(12, 'SAP ERP'), x: 100, y: 50, width: 120, height: 40 })]
const note = (over: Partial<DiagramNote> = {}): DiagramNote => ({ id: NOTE, text: 'Check', color: 'yellow', hiddenInExport: false, x: 10, y: 200, width: 160, height: 80, z: 0, linkedShapeIds: [], createdBy: actor, createdAt: '2026-12-18T10:00:00Z', updatedBy: actor, updatedAt: '2026-12-18T10:00:00Z', ...over })

async function mountCanvas(options: { notes?: DiagramNote[]; editable?: boolean; answer?: (ops: unknown[]) => SubmitResult | undefined } = {}) {
  const presence = editingSession(options.answer as never)
  presence.state.participants.push(MICHAEL)
  const plain = diagramView(shapes(), {}, [])
  const view = { ...plain, notes: options.notes ?? [note()], viewpoint: { ...plain.viewpoint, notation: 'generic' as const } }
  const api = diagramApi({ relaxed: true, me: ME_DIAGRAM_WRITER, shapes: shapes() })
  const wrapper = mount(DiagramCanvas, {
    props: { view, version: view.diagram.version, editable: options.editable ?? true, fetchFn: api, presence },
    global: { plugins: [ui, testRouter()] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, presence }
}

const id = (value: string) => `[data-testid="${value}"]`
const applied = (op: Record<string, unknown>, serverSeq: number): AppliedOperation => ({ serverSeq, diagramVersion: serverSeq, author: AUTHOR, op })

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('the notes on the canvas', () => {
  it('shows the notes of the view', async () => {
    const { wrapper } = await mountCanvas()
    expect(wrapper.get(id(`note-text-${NOTE}`)).text()).toBe('Check')
  })

  it('adds a note by an operation and shows it after the acknowledgement', async () => {
    const { wrapper, presence } = await mountCanvas({ notes: [] })
    await wrapper.get(id('canvas-add-note')).trigger('click')
    await flushPromises()
    const op = presence.sent[0][0] as unknown as Record<string, unknown>
    expect(op).toMatchObject({ kind: 'note.add', color: 'yellow', width: 160, height: 100 })
    expect(wrapper.find(id(`note-${op.target}`)).exists()).toBe(true)
  })

  it('offers no note actions to a reader', async () => {
    const { wrapper } = await mountCanvas({ editable: false })
    expect(wrapper.find(id('canvas-add-note')).exists()).toBe(false)
    expect(wrapper.find(id(`note-actions-${NOTE}`)).exists()).toBe(false)
    expect(wrapper.find(id(`note-${NOTE}`)).exists()).toBe(true)
  })

  it('changes a note with an operation of the changed attribute only', async () => {
    const { wrapper, presence } = await mountCanvas()
    await wrapper.get(id(`note-actions-${NOTE}`)).trigger('click')
    await wrapper.get(id(`note-colour-${NOTE}-blue`)).trigger('click')
    await flushPromises()
    expect(presence.sent[0]).toEqual([{ kind: 'note.set', target: NOTE, color: 'blue' }])
    expect(wrapper.get(id(`note-${NOTE}`)).classes().join(' ')).toContain('sky')
  })

  it('merges the colour of another person with the own text', async () => {
    const { wrapper, presence } = await mountCanvas()
    presence.handlers.applied?.(applied({ kind: 'note.set', target: NOTE, color: 'pink' }, 1))
    presence.handlers.applied?.(applied({ kind: 'note.set', target: NOTE, text: 'Other text' }, 2))
    await flushPromises()
    expect(wrapper.get(id(`note-text-${NOTE}`)).text()).toBe('Other text')
    expect(wrapper.get(id(`note-${NOTE}`)).classes().join(' ')).toContain('pink')
  })

  it('shows a note of another person and removes it when they remove it', async () => {
    const { wrapper, presence } = await mountCanvas({ notes: [] })
    presence.handlers.applied?.(applied({ kind: 'note.add', target: NOTE, text: 'From Michael', x: 5, y: 5, width: 100, height: 50 }, 1))
    await flushPromises()
    expect(wrapper.find(id(`note-${NOTE}`)).exists()).toBe(true)
    presence.handlers.applied?.(applied({ kind: 'note.remove', target: NOTE }, 2))
    await flushPromises()
    expect(wrapper.find(id(`note-${NOTE}`)).exists()).toBe(false)
  })

  it('drops the link of a shape that another person removed', async () => {
    const { wrapper, presence } = await mountCanvas({ notes: [note({ linkedShapeIds: [A] })] })
    expect(wrapper.find(id(`note-link-${NOTE}-${A}`)).exists()).toBe(true)
    presence.handlers.applied?.(applied({ kind: 'shape.remove', target: A }, 1))
    await flushPromises()
    expect(wrapper.find(id(`note-link-${NOTE}-${A}`)).exists()).toBe(false)
    expect(wrapper.find(id(`note-${NOTE}`)).exists()).toBe(true)
  })

  it('links a shape in the link mode with the next click on a shape and cancels it with Escape', async () => {
    const { wrapper, presence } = await mountCanvas()
    await wrapper.get(id(`note-actions-${NOTE}`)).trigger('click')
    await wrapper.get(id(`note-link-start-${NOTE}`)).trigger('click')
    expect(wrapper.find(id('canvas-note-linking')).exists()).toBe(true)
    await wrapper.get(id('canvas-surface')).trigger('keydown', { key: 'Escape' })
    expect(wrapper.find(id('canvas-note-linking')).exists()).toBe(false)
    expect(presence.sent).toHaveLength(0)
    await wrapper.get(id(`note-actions-${NOTE}`)).trigger('click')
    await wrapper.get(id(`note-link-start-${NOTE}`)).trigger('click')
    wrapper.findComponent(VueFlow).vm.$emit('node-click', { node: { id: A }, event: new MouseEvent('click') })
    await flushPromises()
    expect(presence.sent[0]).toEqual([{ kind: 'note.link', target: NOTE, shapeId: A }])
    expect(wrapper.find(id(`note-link-${NOTE}-${A}`)).exists()).toBe(true)
  })

  it('undoes the addition with the inverse operation carrying the number of the server', async () => {
    const { wrapper, presence } = await mountCanvas({ notes: [] })
    await wrapper.get(id('canvas-add-note')).trigger('click')
    await flushPromises()
    await wrapper.get(id('canvas-undo')).trigger('click')
    await flushPromises()
    const inverse = presence.sent[1][0] as unknown as Record<string, unknown>
    expect(inverse).toMatchObject({ kind: 'note.remove', undoOf: 1 })
  })

  it('tells a refused limit and keeps the notes as they are', async () => {
    const { wrapper } = await mountCanvas({ notes: [], answer: () => ({ ok: false, code: 'limit', target: null, index: 0, message: '' }) })
    await wrapper.get(id('canvas-add-note')).trigger('click')
    await flushPromises()
    expect(wrapper.get(id('canvas-failure')).text()).toBe('A limit is exceeded.')
    expect(wrapper.findAll('[data-testid^="note-n"], [data-testid^="note-text-"]')).toHaveLength(0)
  })

  it('offers no new note offline', async () => {
    const { wrapper, presence } = await mountCanvas({ notes: [] })
    ;(presence.state as { status: string }).status = 'reconnecting'
    await flushPromises()
    expect(wrapper.find(id('canvas-add-note')).exists()).toBe(false)
  })
})
