import { Awareness } from 'y-protocols/awareness'
import * as Y from 'yjs'
import type { DocumentConnection } from './connection'
import { fromBase64, MAX_POSITION_BYTES, toBase64, type DocumentParticipant, type ServerMessage } from './protocol'

// The cursors and selections of the other writers of a chapter (design D8 of us-178-document-co-editing): `yCursorPlugin`
// draws them from an `Awareness` that this file fills from the `cursor` messages; awareness updates are never sent. The own
// cursor goes out as two relative positions, at most ten times a second and never above 256 bytes.

/** The most `cursor` messages a person sends per second (the server accepts 30). */
export const CURSOR_PER_SECOND = 10

/** A number of its own for a participant, which is no client ID of the document: awareness states are keyed by number. */
export function awarenessId(participantId: string): number {
  let hash = 2166136261
  for (const character of participantId) hash = Math.imul(hash ^ character.charCodeAt(0), 16777619) >>> 0
  // the high bit is set: it never meets the 31-bit client IDs of the documents
  return (hash | 0x80000000) >>> 0
}

/** The relative position of a message, or undefined for what cannot be read. */
export function decodePosition(text: string | undefined | null): Y.RelativePosition | undefined {
  if (!text) return undefined
  try {
    return Y.decodeRelativePosition(fromBase64(text))
  } catch {
    return undefined
  }
}

export function encodePosition(position: Y.RelativePosition): string | undefined {
  const bytes = Y.encodeRelativePosition(position)
  return bytes.length <= MAX_POSITION_BYTES ? toBase64(bytes) : undefined
}

export interface ChapterPresence {
  awareness: Awareness
  /** the name label of a cursor shows for this long after the participant moved */
  stop(): void
}

/**
 * The awareness of a chapter's document: remote cursors of the participants in the chapter go in, the own cursor goes out.
 * A cursor that cannot be resolved (a position of a state the document does not know) is not shown by the plugin.
 */
export function chapterPresence(options: {
  doc: Y.Doc
  chapter: string
  connection: DocumentConnection
  self: () => { name: string; colour: number } | undefined
}): ChapterPresence {
  const { doc, chapter, connection } = options
  const awareness = new Awareness(doc)
  const known = new Map<string, number>()
  let sendTimer: ReturnType<typeof setTimeout> | undefined
  let lastSent = 0

  const remove = (participantId: string) => {
    const id = known.get(participantId)
    if (id === undefined) return
    known.delete(participantId)
    if (awareness.states.delete(id)) awareness.emit('change', [{ added: [], updated: [], removed: [id] }, 'remote'])
  }

  const participant = (participantId: string): DocumentParticipant | undefined =>
    connection.state.participants.find((candidate) => candidate.participantId === participantId)

  const listener = {
    cursor: (message: Extract<ServerMessage, { type: 'cursor' }>) => {
      if (message.chapter !== chapter) return
      const who = participant(message.participantId)
      const anchor = decodePosition(message.anchor)
      const head = decodePosition(message.head)
      if (!who || !who.writer || !anchor || !head) return remove(message.participantId)
      const id = awarenessId(message.participantId)
      const had = awareness.states.has(id)
      known.set(message.participantId, id)
      awareness.states.set(id, {
        // `color` only has to be valid for the plugin; the builders draw with the token of `colour`
        user: { name: who.displayName, color: '#000000', colour: who.colour },
        cursor: { anchor: Y.relativePositionToJSON(anchor), head: Y.relativePositionToJSON(head) },
      })
      awareness.emit('change', [{ added: had ? [] : [id], updated: had ? [id] : [], removed: [] }, 'remote'])
    },
    participantLeft: remove,
  }
  connection.listeners.add(listener)

  const self = options.self()
  if (self) awareness.setLocalStateField('user', { name: self.name, color: '#000000', colour: self.colour })

  const flush = () => {
    sendTimer = undefined
    lastSent = Date.now()
    const state = awareness.getLocalState() as { cursor?: { anchor: unknown; head: unknown } | null } | null
    if (!state?.cursor || !connection.live()) return
    const anchor = encodePosition(Y.createRelativePositionFromJSON(state.cursor.anchor))
    const head = encodePosition(Y.createRelativePositionFromJSON(state.cursor.head))
    if (anchor && head) connection.send({ type: 'cursor', chapter, anchor, head })
  }
  awareness.on('update', (change: { added: number[]; updated: number[] }, origin: unknown) => {
    if (origin === 'remote') return
    if (![...change.added, ...change.updated].includes(awareness.clientID)) return
    if (sendTimer !== undefined) return
    const wait = Math.max(0, 1000 / CURSOR_PER_SECOND - (Date.now() - lastSent))
    sendTimer = setTimeout(flush, wait)
  })

  return {
    awareness,
    stop() {
      clearTimeout(sendTimer)
      connection.listeners.delete(listener)
      awareness.destroy()
    },
  }
}
