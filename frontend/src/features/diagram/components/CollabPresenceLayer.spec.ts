import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { PX_PER_PT } from '../state/canvasModel'
import type { Participant, Pointer } from '../collab/session'
import CollabPresenceLayer from './CollabPresenceLayer.vue'

const ME: Participant = { participantId: 'me', personId: 1, displayName: 'Kurt', colour: 0 }
const MICHAEL: Participant = { participantId: 'mi', personId: 2, displayName: 'Michael', colour: 1 }
const FRANZ: Participant = { participantId: 'fr', personId: 3, displayName: 'Franz', colour: 2 }
const BOX = { x: 10, y: 20, width: 100, height: 50 }

function layer(props: { pointers?: Record<string, Pointer>; selections?: Record<string, string[]>; viewport?: { x: number; y: number; zoom: number }; participants?: Participant[] }) {
  return mount(CollabPresenceLayer, {
    props: {
      participants: [ME, MICHAEL, FRANZ],
      pointers: {},
      selections: {},
      viewport: { x: 0, y: 0, zoom: 1 },
      bounds: (id: string) => (id === 's1' ? BOX : undefined),
      ...props,
    },
  })
}

// spec diagram/collaboration-session, "Display of presence" (US-161; design D8 of us-161-collaboration-presence)
describe('the presence layer on the canvas', () => {
  it('is hidden from assistive technology and lets every pointer event through', () => {
    const root = layer({}).get('[data-testid="collab-layer"]')
    expect(root.attributes('aria-hidden')).toBe('true')
    expect(root.classes()).toContain('pointer-events-none')
  })

  it.each([
    [1, 0, 0, 5, 7],
    [2, 0, 0, 5, 7],
    [1, 30, -12, 5, 7],
    [2, 30, -12, 5, 7],
  ])('puts a pointer at zoom %i and pan (%i, %i) at pt × scale × zoom + offset', (zoom, x, y, px, py) => {
    const wrapper = layer({ pointers: { mi: { x: px, y: py } }, viewport: { x, y, zoom } })
    const arrow = wrapper.get('[data-testid="presence-pointer-mi"]')
    expect(Number(arrow.attributes('data-left'))).toBeCloseTo(px * PX_PER_PT * zoom + x)
    expect(Number(arrow.attributes('data-top'))).toBeCloseTo(py * PX_PER_PT * zoom + y)
    expect(arrow.text()).toContain('Michael')
  })

  it('hides a pointer that is null or unknown, and never draws the own participant', () => {
    const wrapper = layer({ pointers: { mi: null, me: { x: 1, y: 1 } } })
    expect(wrapper.find('[data-testid="presence-pointer-mi"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="presence-pointer-me"]').exists()).toBe(false)
  })

  it('outlines a selected shape by 2 px and ignores a shape that is not on the canvas', () => {
    const wrapper = layer({ selections: { mi: ['s1', 'gone'] } })
    const outlines = wrapper.findAll('[data-testid^="presence-outline-"]')
    expect(outlines).toHaveLength(1)
    const el = outlines[0].element as HTMLElement
    expect(Number.parseFloat(el.style.left)).toBeCloseTo(10 * PX_PER_PT - 2, 3)
    expect(Number.parseFloat(el.style.width)).toBeCloseTo(100 * PX_PER_PT + 4, 3)
  })

  it('stacks the outlines of two participants on one shape outward by 2 px each', () => {
    const wrapper = layer({ selections: { mi: ['s1'], fr: ['s1'] } })
    const [first, second] = wrapper.findAll('[data-testid^="presence-outline-"]')
    expect(Number.parseFloat((first.element as HTMLElement).style.width)).toBeCloseTo(100 * PX_PER_PT + 4, 3)
    expect(Number.parseFloat((second.element as HTMLElement).style.width)).toBeCloseTo(100 * PX_PER_PT + 8, 3)
  })

  it('has no transition under reduced motion', () => {
    const arrow = layer({ pointers: { mi: { x: 1, y: 1 } } }).get('[data-testid="presence-pointer-mi"]')
    expect(arrow.classes()).toContain('motion-reduce:transition-none')
  })
})
