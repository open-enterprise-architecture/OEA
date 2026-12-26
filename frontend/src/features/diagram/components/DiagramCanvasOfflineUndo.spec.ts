import { VueFlow } from '@vue-flow/core'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { isDeletionPending } from '../../../shared/state/pendingDeletion'
import { edge, ME_DIAGRAM_ARCHITECT, METATYPE_PROCESS, shape } from '../../../test/diagrams'
import type { WireOperation } from '../collab/session'
import { harness, loseConnection, mountOffline, placeOf, reconnect, reset, selectShape, settle, SHAPE, unmountAll, type Mounted, type Server } from '../../../test/offlineHarness'
import { inBody } from '../../../test/body'
import { placeStencil } from '../../../test/stencils'

// spec diagram/collaboration-editing "Undo offline" (US-164 AC10, design D9 of us-164-offline-diagram-editing)

let server: Server
const body = (testid: string) => document.body.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const kind = (op: WireOperation) => (op as unknown as { kind: string }).kind
const undoButton = (wrapper: Mounted['wrapper']) => wrapper.get('[data-testid="canvas-undo"]')

beforeEach(() => {
  server = harness().server
})
afterEach(() => {
  unmountAll()
  reset()
})

async function addBilling(wrapper: Mounted['wrapper']) {
  await placeStencil(wrapper, METATYPE_PROCESS, 'Billing')
  await settle()
}

/** Undoes until nothing is left. */
async function undoAll(wrapper: Mounted['wrapper']) {
  for (let guard = 0; guard < 10 && undoButton(wrapper).attributes('disabled') === undefined; guard++) {
    await undoButton(wrapper).trigger('click')
    await settle()
  }
}

async function openDelete(wrapper: Mounted['wrapper']) {
  wrapper.findComponent(VueFlow).vm.$emit('node-context-menu', { event: new MouseEvent('contextmenu', { clientX: 5, clientY: 6 }), node: { id: SHAPE } })
  await flushPromises()
  await inBody().get('[data-testid="canvas-menu-delete-repository"]').trigger('click')
  await vi.waitFor(() => expect(body('repository-delete-dialog')).not.toBeNull())
  await vi.waitFor(() => expect((body('repository-delete-confirm') as HTMLButtonElement | null)?.disabled).toBe(false))
  body('repository-delete-confirm')!.click()
  await settle(20)
}

describe('undo while offline', () => {
  it.each([
    [100, 100, 'is disabled after the 100th undo'],
    [101, 100, 'keeps only the last 100 gestures'],
  ])('%i gestures: %i undos work, then nothing is left (%s)', async (gestures, undos) => {
    const { wrapper, presence } = await mountOffline(server)
    await loseConnection(presence)
    await selectShape(wrapper, SHAPE)
    for (let index = 0; index < gestures; index++) {
      await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
      await settle()
    }
    for (let index = 0; index < undos; index++) {
      expect(undoButton(wrapper).attributes('disabled')).toBeUndefined()
      await undoButton(wrapper).trigger('click')
      await settle()
    }
    expect(undoButton(wrapper).attributes('disabled')).toBeDefined()
    expect(placeOf(wrapper, SHAPE).x).toBe(100 + 5 * (gestures - undos))
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe(gestures > undos ? 'Offline – 1 change kept on this device' : 'Offline')
  }, 60_000)

  it('takes back an offline creation without sending anything', async () => {
    const { wrapper, presence } = await mountOffline(server)
    await loseConnection(presence)
    await addBilling(wrapper)
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline – 2 changes kept on this device')
    await undoAll(wrapper)
    expect(wrapper.findAll('.vue-flow__node')).toHaveLength(1)
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline')
    await reconnect(presence)
    expect(presence.replays).toEqual([])
    expect(presence.sent).toEqual([])
  })

  it('takes a move of a shape off the grid back to its former place (12.34, 7), not to a grid line (US-121)', async () => {
    const { wrapper, presence } = await mountOffline(server, { shapes: [shape({ x: 12.34, y: 7 })] })
    await loseConnection(presence)
    await selectShape(wrapper, SHAPE)
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
    await settle()
    expect(placeOf(wrapper, SHAPE)).toEqual({ x: 15, y: 7 })
    await undoButton(wrapper).trigger('click')
    await settle()
    expect(placeOf(wrapper, SHAPE)).toEqual({ x: 12.34, y: 7 })
  })

  it('takes back a move made offline: the shape returns and the count drops', async () => {
    const { wrapper, presence } = await mountOffline(server)
    await loseConnection(presence)
    await selectShape(wrapper, SHAPE)
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
    await settle()
    expect(placeOf(wrapper, SHAPE).x).toBe(105)
    await undoButton(wrapper).trigger('click')
    await settle()
    expect(placeOf(wrapper, SHAPE).x).toBe(100)
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline')
  })

  it('does not undo a deletion from the repository that was confirmed, online or offline', async () => {
    const mounted = await mountOffline(server, { shapes: [shape()], edges: [edge()], canDelete: true, me: ME_DIAGRAM_ARCHITECT })
    await openDelete(mounted.wrapper)
    expect(mounted.presence.sent.flat().map(kind)).toContain('entity.delete')
    await settle(20)
    // the deletion stands as a gesture in the history: "Undo" answers that it cannot be undone and changes nothing
    await undoButton(mounted.wrapper).trigger('click')
    await settle()
    expect(mounted.wrapper.text()).toContain('This change cannot be undone.')
    expect(mounted.presence.sent.flat().filter((op) => kind(op) === 'entity.create')).toEqual([])
  })

  it('undoes a deletion that was not sent yet locally: the shapes return and the entity is no longer pending', async () => {
    const mounted = await mountOffline(server, { shapes: [shape()], edges: [edge()], canDelete: true, me: ME_DIAGRAM_ARCHITECT })
    await loseConnection(mounted.presence)
    await openDelete(mounted.wrapper)
    expect(isDeletionPending(12)).toBe(true)
    expect(mounted.wrapper.find(`[data-testid="shape-${SHAPE}"]`).exists()).toBe(false)
    await undoButton(mounted.wrapper).trigger('click')
    await settle()
    expect(isDeletionPending(12)).toBe(false)
    expect(mounted.wrapper.find(`[data-testid="shape-${SHAPE}"]`).exists()).toBe(true)
    expect(mounted.wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline')
    await reconnect(mounted.presence)
    expect(mounted.presence.replays).toEqual([])
  })
})
