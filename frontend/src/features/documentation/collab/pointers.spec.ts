import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import * as Y from 'yjs'
import DocumentPointers from '../components/DocumentPointers.vue'
import { DocumentConnection, type SocketLike } from './connection'
import { POINTER_TTL_MS, usePointers, type PointerView } from './pointers'
import { toBase64 } from './protocol'

// spec repository/documentation-collaboration "Mouse pointers" (design D8 of us-178-document-co-editing)
class Socket implements SocketLike {
  readyState = 1

  onopen: SocketLike['onopen'] = null

  onmessage: SocketLike['onmessage'] = null

  onclose: SocketLike['onclose'] = null

  onerror: SocketLike['onerror'] = null

  send() {}

  close() {}

  say(message: unknown) {
    this.onmessage?.({ data: JSON.stringify(message) })
  }
}

const person = (id: string, writer: boolean, chapter: string | null) => ({ participantId: id, personId: 5, displayName: id, colour: 1, writer, chapter })

function setup(resolve: (position: Y.RelativePosition) => number | undefined = () => undefined, hasText = () => true) {
  const socket = new Socket()
  const connection = new DocumentConnection({ path: '/x', location: { protocol: 'http:', host: 'h' }, createSocket: () => socket })
  connection.open()
  let now = 1000
  let seen: PointerView[] = []
  const Host = defineComponent({
    setup() {
      const { pointers } = usePointers(() => connection, () => 'c1', resolve, hasText, () => now)
      return () => {
        seen = pointers.value
        return h('div')
      }
    },
  })
  const wrapper = mount(Host)
  return { socket, connection, wrapper, seen: () => seen, advance: (ms: number) => (now += ms) }
}

const pointer = (id: string, extra: Record<string, unknown> = {}) => ({ type: 'pointer', chapter: 'c1', participantId: id, block: 2, position: null, x: 0.25, y: 0.75, ...extra })

describe('the pointers of the others', () => {
  it('shows a reader by the index of the block', async () => {
    const { socket, seen } = setup()
    socket.say({ type: 'welcome', participantId: 'me', participants: [person('me', true, 'c1'), person('rita', false, 'c1')] })
    socket.say(pointer('rita'))
    await nextTick()
    expect(seen()).toEqual([expect.objectContaining({ participantId: 'rita', block: 2, x: 0.25, y: 0.75 })])
  })

  it('resolves the position of a writer, which moves with an insertion above', async () => {
    let block = 3
    const doc = new Y.Doc()
    const position = Y.createRelativePositionFromTypeIndex(doc.getText('t'), 0)
    const { socket, seen } = setup(() => block)
    socket.say({ type: 'welcome', participantId: 'me', participants: [person('me', true, 'c1'), person('wolf', true, 'c1')] })
    socket.say(pointer('wolf', { block: 0, position: toBase64(Y.encodeRelativePosition(position)) }))
    await nextTick()
    expect(seen()[0]!.block).toBe(3)
    block = 4
    socket.say(pointer('wolf', { block: 0, position: toBase64(Y.encodeRelativePosition(position)) }))
    await nextTick()
    expect(seen()[0]!.block).toBe(4)
  })

  it('shows nothing for a position that does not resolve', async () => {
    const doc = new Y.Doc()
    const position = Y.createRelativePositionFromTypeIndex(doc.getText('t'), 0)
    const { socket, seen } = setup(() => undefined)
    socket.say({ type: 'welcome', participantId: 'me', participants: [person('me', true, 'c1'), person('wolf', true, 'c1')] })
    socket.say(pointer('wolf', { position: toBase64(Y.encodeRelativePosition(position)) }))
    await nextTick()
    expect(seen()).toEqual([])
  })

  it('takes the block index when this client holds no text', async () => {
    const doc = new Y.Doc()
    const position = Y.createRelativePositionFromTypeIndex(doc.getText('t'), 0)
    const { socket, seen } = setup(() => 9, () => false)
    socket.say({ type: 'welcome', participantId: 'me', participants: [person('me', false, 'c1'), person('wolf', true, 'c1')] })
    socket.say(pointer('wolf', { position: toBase64(Y.encodeRelativePosition(position)) }))
    await nextTick()
    expect(seen()[0]!.block).toBe(2)
  })

  it('hides a pointer of another chapter, of a person who went elsewhere or left', async () => {
    const { socket, seen } = setup()
    socket.say({ type: 'welcome', participantId: 'me', participants: [person('me', true, 'c1'), person('rita', false, 'c1'), person('tom', false, 'c1')] })
    socket.say(pointer('rita'))
    socket.say(pointer('tom', { chapter: 'c2' }))
    await nextTick()
    expect(seen().map((entry) => entry.participantId)).toEqual(['rita'])
    socket.say({ type: 'placed', participantId: 'rita', chapter: 'c2' })
    await nextTick()
    expect(seen()).toEqual([])
    socket.say({ type: 'placed', participantId: 'rita', chapter: 'c1' })
    await nextTick()
    expect(seen()).toHaveLength(1)
    socket.say({ type: 'left', participant: 'rita' })
    await nextTick()
    expect(seen()).toEqual([])
  })

  it('forgets a pointer that did not move for 5 s: the last second before stays', async () => {
    const { socket, seen, advance } = setup()
    socket.say({ type: 'welcome', participantId: 'me', participants: [person('me', true, 'c1'), person('rita', false, 'c1')] })
    socket.say(pointer('rita'))
    await nextTick()
    expect(POINTER_TTL_MS).toBe(5000)
    advance(POINTER_TTL_MS)
    await new Promise((resolve) => setTimeout(resolve, 1100))
    expect(seen()).toHaveLength(1)
    advance(1)
    await new Promise((resolve) => setTimeout(resolve, 1100))
    expect(seen()).toEqual([])
  })
})

describe('the layer of pointers', () => {
  it('is hidden from assistive technology, takes no pointer events and has no transition', () => {
    const wrapper = mount(DocumentPointers, { props: { pointers: [{ participantId: 'a', name: 'Rita', colour: 1, block: 0, x: 0.5, y: 0.5 }], blocks: undefined, root: undefined } })
    const layer = wrapper.get('[data-testid="document-pointers"]')
    expect(layer.attributes('aria-hidden')).toBe('true')
    expect(layer.classes()).toContain('pointer-events-none')
    expect(wrapper.html()).not.toContain('transition')
  })

  it('places a pointer by the block it belongs to and shows none for a block that is not there', () => {
    const root = document.createElement('div')
    const blocks = document.createElement('div')
    blocks.append(document.createElement('p'), document.createElement('p'))
    root.append(blocks)
    const wrapper = mount(DocumentPointers, {
      props: {
        pointers: [
          { participantId: 'a', name: 'Rita', colour: 1, block: 1, x: 0.5, y: 0.5 },
          { participantId: 'b', name: 'Tom', colour: 2, block: 7, x: 0.5, y: 0.5 },
        ],
        blocks,
        root,
      },
    })
    expect(wrapper.findAll('[data-testid="document-pointer"]')).toHaveLength(1)
    expect(wrapper.text()).toContain('Rita')
  })
})
