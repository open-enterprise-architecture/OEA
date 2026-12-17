import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor } from 'storybook/test'
import { pxToPt, ptToPx } from '../state/canvasModel'
import { sameState } from './apply'
import CollabCanvas from './CollabCanvas.vue'
import { SimulatedServer } from './simulatedServer'
import { diagramOf } from './testing'

// The drag test of the collaboration spike (US-160 AC3, design D4 and D7 of us-160-collaboration-spike): Vue Flow with the
// adapter of the displayed state, a real pointer drag in Chromium and operations of others that arrive during it. This is not
// a screen of docs/screens/SCREENS.md. Kurt is the participant at the canvas, Franz and Michael are simulated.
const meta: Meta<typeof CollabCanvas> = {
  title: 'Collaboration/Canvas rebase',
  component: CollabCanvas,
}

export default meta
type Story = StoryObj<typeof meta>

/** Six shapes on a grid, shown to Kurt, Franz and Michael by one server. */
function session() {
  const server = new SimulatedServer(diagramOf(6))
  const grid: [number, number][] = [
    [20, 20],
    [200, 20],
    [380, 20],
    [20, 150],
    [200, 150],
    [380, 150],
  ]
  grid.forEach(([x, y], index) => {
    const shape = server.state.shapes.get(`s${index + 1}`)!
    server.state.shapes.set(shape.id, { ...shape, x, y })
  })
  for (const name of ['kurt', 'franz', 'michael']) server.connect(name)
  return server
}

type Loaded = { server: SimulatedServer }

const render: Story['render'] = (_args, { loaded }) => ({
  components: { CollabCanvas },
  setup: () => ({ server: (loaded as Loaded).server }),
  template: '<CollabCanvas :server="server" client-id="kurt" />',
})

const settle = () => new Promise<void>((resolve) => requestAnimationFrame(() => requestAnimationFrame(() => resolve())))

function nodeOf(canvasElement: HTMLElement, id: string): HTMLElement | null {
  return canvasElement.querySelector<HTMLElement>(`.vue-flow__node[data-id="${id}"]`)
}

function paneOf(canvasElement: HTMLElement): DOMRect {
  return canvasElement.querySelector('.vue-flow__pane')!.getBoundingClientRect()
}

/** The position of the node relative to the pane, in px. */
function positionOf(canvasElement: HTMLElement, id: string): { x: number; y: number } {
  const box = nodeOf(canvasElement, id)!.getBoundingClientRect()
  const pane = paneOf(canvasElement)
  return { x: box.left - pane.left, y: box.top - pane.top }
}

/**
 * Kurt drags SAP ERP while Franz and Michael move it and other shapes 20 times: the dragged shape stays under the pointer, the
 * other shapes move, and after the release all participants show the same state, with the position of Kurt's release.
 */
export const DragWhileOthersMove: Story = {
  loaders: [async () => ({ server: session() })],
  render,
  play: async ({ canvasElement, loaded }) => {
    const { server } = loaded as Loaded
    const user = userEvent.setup()
    await waitFor(() => expect(nodeOf(canvasElement, 's1')).not.toBeNull())
    const node = nodeOf(canvasElement, 's1')!
    const start = node.getBoundingClientRect()
    let pointer = { clientX: start.left + start.width / 2, clientY: start.top + start.height / 2 }
    await user.pointer({ keys: '[MouseLeft>]', target: node, coords: pointer })
    const others = ['s2', 's3', 's4', 's5', 's6']
    for (let step = 0; step < 20; step++) {
      pointer = { clientX: pointer.clientX + 6, clientY: pointer.clientY + 4 }
      await user.pointer({ target: node, coords: pointer })
      // an operation of another participant arrives during the drag: the dragged shape on even steps, another shape on odd ones
      const remote = step % 2 === 0 ? 's1' : others[(step >> 1) % others.length]!
      const x = 300 + step * 3
      const y = 200 + step * 2
      server.submit(step % 4 === 0 ? 'franz' : 'michael', { kind: 'shape.move', shapeId: remote, x, y })
      server.flush()
      await settle()
      // the dragged node stays under the pointer
      const box = nodeOf(canvasElement, 's1')!.getBoundingClientRect()
      expect(pointer.clientX).toBeGreaterThanOrEqual(box.left)
      expect(pointer.clientX).toBeLessThanOrEqual(box.right)
      expect(pointer.clientY).toBeGreaterThanOrEqual(box.top)
      expect(pointer.clientY).toBeLessThanOrEqual(box.bottom)
      // the other shape is shown at the position of the remote operation
      if (remote !== 's1') {
        await waitFor(() => {
          const position = positionOf(canvasElement, remote)
          expect(Math.abs(position.x - ptToPx(x))).toBeLessThan(1)
          expect(Math.abs(position.y - ptToPx(y))).toBeLessThan(1)
        })
      }
    }
    // the release sends exactly one move of Kurt, at the position where the node was dropped
    const dropped = positionOf(canvasElement, 's1')
    await user.pointer({ keys: '[/MouseLeft]', target: node, coords: pointer })
    await waitFor(() => expect(server.sent.filter((op) => op.clientId === 'kurt')).toHaveLength(1))
    const move = server.sent.find((op) => op.clientId === 'kurt')!
    expect(move).toMatchObject({ kind: 'shape.move', shapeId: 's1' })
    if (move.kind === 'shape.move') {
      expect(Math.abs(move.x - pxToPt(dropped.x))).toBeLessThan(1)
      expect(Math.abs(move.y - pxToPt(dropped.y))).toBeLessThan(1)
    }
    // before the confirmation Kurt sees his own value; after it all participants show the server value
    expect(server.participants.get('kurt')!.pending).toHaveLength(1)
    server.flush()
    await settle()
    const shape = server.state.shapes.get('s1')!
    await waitFor(() => {
      const position = positionOf(canvasElement, 's1')
      expect(Math.abs(position.x - ptToPx(shape.x))).toBeLessThan(1)
      expect(Math.abs(position.y - ptToPx(shape.y))).toBeLessThan(1)
    })
    for (const participant of server.participants.values()) {
      expect(participant.pending).toHaveLength(0)
      expect(sameState(participant.displayed, server.state)).toBe(true)
    }
  },
}

/** Michael deletes the shape Kurt is dragging: it disappears for Kurt, the drag ends and no move of it is sent. */
export const RemoteDeleteDuringDrag: Story = {
  loaders: [async () => ({ server: session() })],
  render,
  play: async ({ canvasElement, loaded }) => {
    const { server } = loaded as Loaded
    const user = userEvent.setup()
    await waitFor(() => expect(nodeOf(canvasElement, 's5')).not.toBeNull())
    const node = nodeOf(canvasElement, 's5')!
    const start = node.getBoundingClientRect()
    let pointer = { clientX: start.left + start.width / 2, clientY: start.top + start.height / 2 }
    await user.pointer({ keys: '[MouseLeft>]', target: node, coords: pointer })
    for (let step = 0; step < 3; step++) {
      pointer = { clientX: pointer.clientX + 6, clientY: pointer.clientY + 4 }
      await user.pointer({ target: node, coords: pointer })
    }
    server.submit('michael', { kind: 'shape.delete', shapeId: 's5' })
    server.flush()
    await waitFor(() => expect(nodeOf(canvasElement, 's5')).toBeNull())
    // the pointer moves on and is released: the node is gone, nothing is sent
    const pane = canvasElement.querySelector<HTMLElement>('.vue-flow__pane')!
    for (let step = 0; step < 3; step++) {
      pointer = { clientX: pointer.clientX + 6, clientY: pointer.clientY + 4 }
      await user.pointer({ target: pane, coords: pointer })
    }
    await user.pointer({ keys: '[/MouseLeft]', target: pane, coords: pointer })
    await settle()
    expect(server.sent.filter((op) => op.clientId === 'kurt')).toHaveLength(0)
    expect(server.state.shapes.get('s5')?.deleted).toBe(true)
    expect(nodeOf(canvasElement, 's5')).toBeNull()
    expect(nodeOf(canvasElement, 's6')).not.toBeNull()
    expect(sameState(server.participants.get('kurt')!.displayed, server.state)).toBe(true)
  },
}
