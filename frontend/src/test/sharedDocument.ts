import * as Y from 'yjs'
import type { SocketLike } from '../features/documentation/collab/connection'
import { FRAGMENT } from '../features/documentation/collab/codec'
import { toBase64, type ClientMessage, type DocumentParticipant, type ServerMessage } from '../features/documentation/collab/protocol'
import { World, type SimClient } from '../features/documentation/collab/simulation'
import { sharedCodec } from '../features/documentation/state/sharedCodec'
import type { FakeChapter } from './documentation'

// The documentation page on the simulated server of `simulation.ts` (us-178-document-co-editing), for specs, stories and the
// browser test: the sockets of all pages end in one world. In specs the time is advanced by hand, elsewhere it follows the clock.

export const ME_WRITING: DocumentParticipant = { participantId: 'me', personId: 12, displayName: 'Michael', colour: 0, writer: true, chapter: null }
export const BEN_WRITING: DocumentParticipant = { participantId: 'ben', personId: 7, displayName: 'Ben Beispiel', colour: 2, writer: true, chapter: null }
export const ANNA_READING: DocumentParticipant = { participantId: 'anna', personId: 9, displayName: 'Anna Architektin', colour: 4, writer: false, chapter: null }

/** What a socket of a page is for the simulated network. */
interface PageClient {
  conn: number | null
  name: string
  session: { receive: (message: ServerMessage) => void; unsaved: boolean; joined: boolean }
}

/** A socket of the page that ends at the simulated server. */
export class SimSocket implements SocketLike {
  readyState = 1

  onopen: SocketLike['onopen'] = null

  onmessage: SocketLike['onmessage'] = null

  onclose: SocketLike['onclose'] = null

  onerror: SocketLike['onerror'] = null

  readonly sent: ClientMessage[] = []

  readonly url: string

  private readonly client: PageClient

  private readonly world: World

  constructor(world: World, url: string, person = 'Michael') {
    this.world = world
    this.url = url
    this.client = { conn: world.server.connect(person), name: person, session: { receive: (message) => this.say(message), unsaved: false, joined: true } }
    world.bind(this.client as unknown as SimClient)
  }

  say(message: unknown) {
    this.onmessage?.({ data: JSON.stringify(message) })
  }

  send(data: string) {
    const message = JSON.parse(data) as ClientMessage
    this.sent.push(message)
    if (this.client.conn !== null) this.world.toServer(this.client as unknown as SimClient, message)
  }

  private end() {
    if (this.client.conn === null) return
    this.world.unbind(this.client as unknown as SimClient)
    this.world.server.disconnect(this.client.conn)
    this.client.conn = null
    this.readyState = 3
  }

  close() {
    this.end()
  }

  drop(code: number, reason = '') {
    this.end()
    this.onclose?.({ code, reason })
  }
}

/** A world whose chapters hold the saved text of the fake backend. */
export function documentWorld(chapters: FakeChapter[], delay: [number, number] = [0, 0]): World {
  const world = new World({ seed: 5, codec: sharedCodec(), delay })
  for (const chapter of chapters) Object.assign(world.server.chapterOf(chapter.id), { content: chapter.content ?? '', version: 1 })
  return world
}

export interface LiveDocument {
  world: World
  sockets: SimSocket[]
  createSocket: (url: string) => SimSocket
  stop: () => void
}

/** The world with the time of the clock: every socket is welcomed at once, unless `offline` is set. */
export function liveDocument(chapters: FakeChapter[], options: { person?: string; others?: DocumentParticipant[]; world?: World; me?: DocumentParticipant; offline?: () => boolean } = {}): LiveDocument {
  const world = options.world ?? documentWorld(chapters)
  const sockets: SimSocket[] = []
  const me = options.me ?? ME_WRITING
  let last = Date.now()
  const timer = options.world
    ? undefined
    : setInterval(() => {
        const now = Date.now()
        world.time.advance(now - last)
        last = now
      }, 20)
  return {
    world,
    sockets,
    createSocket: (url) => {
      const socket = new SimSocket(world, url, options.person)
      sockets.push(socket)
      setTimeout(() => {
        if (options.offline?.()) return socket.drop(1006)
        socket.say({ type: 'welcome', participantId: me.participantId, participants: [me, ...(options.others ?? [])] })
      }, 0)
      return socket
    },
    stop: () => clearInterval(timer),
  }
}

/** The position of a character of the block, as a `cursor` message carries it. */
export function positionIn(doc: Y.Doc, block: number, offset: number): string {
  const element = doc.getXmlFragment(FRAGMENT).get(block) as Y.XmlElement
  return toBase64(Y.encodeRelativePosition(Y.createRelativePositionFromTypeIndex(element.get(0) as Y.XmlText, offset)))
}

/** The shared text of a chapter as the server holds it, or undefined while nobody opened it. */
export function sharedDoc(world: World, chapter: string): Y.Doc | undefined {
  const state = world.server.states.get(chapter)
  if (!state || state.seq === 0) return undefined
  const doc = new Y.Doc()
  if (state.snapshot) Y.applyUpdate(doc, state.snapshot)
  for (const row of state.rows) Y.applyUpdate(doc, row.bytes)
  return doc
}
