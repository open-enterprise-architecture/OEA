import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import type { DocumentConnection, DocumentListener } from './connection'
import { CURSOR_PER_SECOND, decodePosition } from './presence'
import type { ServerMessage } from './protocol'
import * as Y from 'yjs'

// The mouse pointers of the others over a chapter (design D8 of us-178-document-co-editing): everybody sends and sees them,
// writers by the position of the block in the shared text (it moves with insertions above), readers by the index of the
// block. A pointer that did not move for 5 s is gone; so is one of a participant who left or went to another chapter.

export const POINTER_TTL_MS = 5000

export interface PointerView {
  participantId: string
  name: string
  colour: number
  block: number
  x: number
  y: number
}

/** The pointers of the participants in `chapter`; `resolve` turns the position of a writer into the index of a block. */
export function usePointers(
  connection: () => DocumentConnection | undefined,
  chapter: () => string | undefined,
  resolve: (position: Y.RelativePosition) => number | undefined,
  /** whether this client holds the text of the chapter, so that it can resolve a position */
  hasText: () => boolean = () => true,
  now: () => number = Date.now,
) {
  const received = reactive(new Map<string, { block: number; position: string | null; x: number; y: number; at: number; chapter: string }>())
  const tick = ref(0)
  let attached: DocumentConnection | undefined
  const listener: DocumentListener = {
    pointer: (message: Extract<ServerMessage, { type: 'pointer' }>) => {
      received.set(message.participantId, { block: message.block, position: message.position ?? null, x: message.x, y: message.y, at: now(), chapter: message.chapter })
    },
    participantLeft: (participantId) => {
      received.delete(participantId)
    },
  }
  const timer = setInterval(() => {
    for (const [id, value] of received) if (now() - value.at > POINTER_TTL_MS) received.delete(id)
    tick.value++
  }, 1000)
  const attach = () => {
    const current = connection()
    if (current === attached) return
    attached?.listeners.delete(listener)
    attached = current
    current?.listeners.add(listener)
  }
  attach()
  onBeforeUnmount(() => {
    clearInterval(timer)
    attached?.listeners.delete(listener)
  })
  const pointers = computed<PointerView[]>(() => {
    void tick.value
    attach()
    const current = connection()
    if (!current) return []
    const result: PointerView[] = []
    for (const [participantId, value] of received) {
      if (value.chapter !== chapter()) continue
      const who = current.state.participants.find((candidate) => candidate.participantId === participantId)
      // a pointer of a participant who is not in this chapter any more is gone with the next message of its place
      if (!who || current.state.where[participantId] !== chapter()) continue
      let block: number | undefined = value.block
      // a writer's position moves with the text; one that cannot be resolved is not shown
      if (who.writer && value.position !== null && hasText()) {
        const position = decodePosition(value.position)
        block = position ? resolve(position) : undefined
      }
      if (block === undefined) continue
      result.push({ participantId, name: who.displayName, colour: who.colour, block, x: value.x, y: value.y })
    }
    return result
  })
  return { pointers }
}

/** Sends the pointer over `root`: the index of the block under the mouse and the place in it, at most ten times a second. */
export function usePointerSender(
  options: { blocks: () => HTMLElement | undefined; send: (block: number, x: number, y: number) => void },
) {
  let last = 0
  const move = (event: MouseEvent) => {
    const now = Date.now()
    if (now - last < 1000 / CURSOR_PER_SECOND) return
    const container = options.blocks()
    if (!container) return
    let node = event.target as HTMLElement | null
    while (node && node.parentElement !== container) node = node.parentElement
    if (!node) return
    const rect = node.getBoundingClientRect()
    const fraction = (value: number, size: number) => (size > 0 ? Math.min(1, Math.max(0, value / size)) : 0)
    last = now
    options.send(Array.prototype.indexOf.call(container.children, node), fraction(event.clientX - rect.left, rect.width), fraction(event.clientY - rect.top, rect.height))
  }
  const attach = (element: HTMLElement | undefined) => element?.addEventListener('mousemove', move)
  return { attach, detach: (element: HTMLElement | undefined) => element?.removeEventListener('mousemove', move), move }
}
