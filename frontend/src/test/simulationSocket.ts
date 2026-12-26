import type { ClientMessage, ServerMessage } from '../features/documentation/collab/protocol'
import type { SocketLike } from '../features/documentation/collab/connection'
import type { World } from '../features/documentation/collab/simulation'

// A WebSocket of the specs on the simulated server of the session tests: the document connection talks to `SimServer` through it, in virtual
// time. Besides the chapter messages it answers `rename` and lets a spec say a message of the server (`access`, `chapter-closed`) or close the
// socket with a code (4401, 4403, 4404). Used by the specs of the runner and of the page with the keeper.

export class SimulatedSocket implements SocketLike {
  readyState = 1

  onopen: SocketLike['onopen'] = null

  onmessage: SocketLike['onmessage'] = null

  onclose: SocketLike['onclose'] = null

  onerror: SocketLike['onerror'] = null

  readonly conn: number

  private readonly world: World

  private readonly farm: SimulatedFarm

  readonly url: string

  /** The virtual time the socket was created at. */
  readonly at: number

  constructor(world: World, farm: SimulatedFarm, url: string, person: string) {
    this.at = world.time.now()
    this.world = world
    this.farm = farm
    this.url = url
    this.conn = world.server.connect(person)
    farm.sockets.set(this.conn, this)
    // the welcome comes after the connection exists
    world.time.setTimeout(() => this.deliver({ type: 'welcome', participantId: person, participants: [] }), 10)
  }

  deliver(message: ServerMessage): void {
    if (this.readyState !== 1) return
    this.onmessage?.({ data: JSON.stringify(message) })
  }

  send(data: string): void {
    if (this.readyState !== 1) return
    const message = JSON.parse(data) as ClientMessage
    this.farm.sent.push({ url: this.url, message })
    const at = this.world.time.now() + this.farm.delay
    this.world.time.schedule(at, () => {
      if (this.readyState !== 1) return
      if (message.type === 'rename') this.farm.rename(this, message)
      else this.world.server.handle(this.conn, message)
    })
  }

  close(): void {
    if (this.readyState === 3) return
    this.readyState = 3
    this.world.server.disconnect(this.conn)
    this.farm.sockets.delete(this.conn)
  }

  /** The server closes the socket with a code. */
  drop(code: number): void {
    if (this.readyState === 3) return
    this.readyState = 3
    this.world.server.disconnect(this.conn)
    this.farm.sockets.delete(this.conn)
    this.onclose?.({ code, reason: '' })
  }
}

/** The sockets of a spec: what was sent, the titles the server holds, and the rejection of an alias. */
export class SimulatedFarm {
  readonly sockets = new Map<number, SimulatedSocket>()

  readonly created: SimulatedSocket[] = []

  readonly sent: Array<{ url: string; message: ClientMessage }> = []

  /** The delay of a message to the server in ms. */
  delay = 10

  /** Holds a message of the server back by this many ms more (to make a save late); 0 or undefined: none. */
  extraDelay: ((message: ServerMessage) => number) | undefined

  /** Aliases the server refuses (`rename-rejected`). */
  takenAliases = new Set<string>()

  readonly world: World

  private readonly person: string

  constructor(world: World, person = 'me') {
    this.world = world
    this.person = person
    // connections of the world's own clients (`SimClient`) keep their way
    const own = world.server.deliver
    world.server.deliver = (conn, message) => {
      const socket = this.sockets.get(conn)
      if (!socket) return own(conn, message)
      world.time.schedule(world.time.now() + this.delay + (this.extraDelay?.(message) ?? 0), () => socket.deliver(message))
    }
  }

  /** The `createSocket` of a connection. */
  readonly createSocket = (url: string): SocketLike => {
    const socket = new SimulatedSocket(this.world, this, url, this.person)
    this.created.push(socket)
    return socket
  }

  rename(socket: SimulatedSocket, message: Extract<ClientMessage, { type: 'rename' }>): void {
    if (message.alias !== null && this.takenAliases.has(message.alias)) {
      socket.deliver({ type: 'rename-rejected', chapter: message.chapter, field: 'alias', reason: 'taken' })
      return
    }
    socket.deliver({ type: 'renamed', chapter: message.chapter, title: message.title, alias: message.alias, participant: this.person })
  }

  /** The messages of one type sent by the clients. */
  messages<T extends ClientMessage['type']>(type: T): Array<Extract<ClientMessage, { type: T }>> {
    return this.sent.filter((entry) => entry.message.type === type).map((entry) => entry.message as Extract<ClientMessage, { type: T }>)
  }
}
