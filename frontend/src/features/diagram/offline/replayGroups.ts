import { utf8Bytes } from '../collab/diffOperations'
import type { WireOperation } from '../collab/session'

// The groups of a replay (US-164, design D4 of us-164-offline-diagram-editing): the operations between the confirmed and the shown state
// are grouped by element, dependent groups are merged, and whole groups are packed into messages of at most 500 operations and 262,144
// bytes. The server applies each group whole or not at all, so a group is never split.

type Op = Record<string, unknown>

/** The most operations of a message and of a group. */
export const MAX_REPLAY_OPERATIONS = 500
/** The most bytes of a message frame. */
export const MAX_REPLAY_BYTES = 262_144
/** The server takes 20 messages and 500 operations per second; the client keeps a little behind it. */
export const RATE_WINDOW_MS = 1_050
export const RATE_MESSAGES = 20
export const RATE_OPERATIONS = 500

/** What the grouping needs to know about the shown and confirmed state. */
export interface ElementLookup {
  /** the entity (ID or new key) of a shape; `undefined` when the shape is unknown */
  entityOfShape(shapeId: string): string | undefined
  /** the connection (ID or new key) of an edge */
  connectionOfEdge(edgeId: string): string | undefined
}

const asString = (value: unknown) => (typeof value === 'string' ? value : undefined)
/** An ID of the lookup: digits are a stored entity or connection, anything else the key of a new one. */
const keyOf = (raw: string) => (/^[0-9]+$/.test(raw) ? `e:${raw}` : `new:${raw}`)

/** The element an operation belongs to: `e:<id>` (entity or connection), `new:<key>`, `line:<id>` or the shape or edge itself. */
function elementOf(op: Op, lookup: ElementLookup): string {
  const target = String(op.target)
  switch (op.kind) {
    case 'entity.create':
    case 'connection.create':
      return `new:${asString(op.newEntityKey) ?? asString(op.newConnectionKey) ?? target}`
    case 'shape.add': {
      if (asString(op.newEntityKey)) return `new:${op.newEntityKey}`
      return typeof op.entityId === 'number' ? `e:${op.entityId}` : `shape:${target}`
    }
    case 'shape.set':
    case 'shape.remove':
      { const raw = lookup.entityOfShape(target); return raw !== undefined ? keyOf(raw) : `shape:${target}` }
    case 'edge.add': {
      if (asString(op.newConnectionKey)) return `new:${op.newConnectionKey}`
      return typeof op.connectionId === 'number' ? `e:${op.connectionId}` : `edge:${target}`
    }
    case 'edge.set':
    case 'edge.remove':
      { const raw = lookup.connectionOfEdge(target); return raw !== undefined ? keyOf(raw) : `edge:${target}` }
    case 'line.add':
    case 'line.remove':
      return `line:${target}`
    case 'note.add':
    case 'note.set':
    case 'note.remove':
    case 'note.link':
    case 'note.unlink':
      return `note:${target}`
    default:
      // entity.set, entity.parent, entity.delete: the target is the entity or connection ID
      return keyOf(target)
  }
}

/** The things an operation points at that another group may create: new entity keys, new connection keys, shape and edge IDs. */
function references(op: Op): string[] {
  const refs = [op.shapeId, op.parentShapeId, op.sourceShapeId, op.targetShapeId, op.childShapeId, op.parentNewEntityKey, op.targetNewEntityKey, op.newEntityKey, op.newConnectionKey]
  return refs.flatMap((ref) => (typeof ref === 'string' ? [ref] : []))
}

/** What an operation creates, by the ID another operation names it with. */
function creates(op: Op): string | undefined {
  switch (op.kind) {
    case 'entity.create':
      return asString(op.newEntityKey) ?? String(op.target)
    case 'connection.create':
      return asString(op.newConnectionKey) ?? String(op.target)
    case 'shape.add':
    case 'edge.add':
    case 'line.add':
      return String(op.target)
    default:
      return undefined
  }
}

/**
 * Groups the operations per element, in the order of their first operation. A group that references something another group creates
 * (a new entity with its shapes, a connection between new entities, an existing shape moved into a new container, a line to a new
 * shape) is merged with that group, so that no group depends on another and the order of the groups does not matter.
 */
export function groupOperations(ops: WireOperation[], lookup: ElementLookup): WireOperation[][] {
  const list = ops as unknown as Op[]
  const parent = new Map<string, string>()
  const find = (key: string): string => {
    let root = key
    while (parent.has(root) && parent.get(root) !== root) root = parent.get(root)!
    parent.set(key, root)
    return root
  }
  const union = (a: string, b: string) => {
    const ra = find(a)
    const rb = find(b)
    if (ra !== rb) parent.set(rb, ra)
  }
  const elements = list.map((op) => elementOf(op, lookup))
  elements.forEach((element) => parent.set(element, find(element)))
  const creator = new Map<string, string>()
  list.forEach((op, index) => {
    const created = creates(op)
    if (created !== undefined) creator.set(created, elements[index]!)
  })
  list.forEach((op, index) => {
    for (const ref of references(op)) {
      const maker = creator.get(ref)
      if (maker !== undefined) union(elements[index]!, maker)
    }
  })
  const groups = new Map<string, WireOperation[]>()
  list.forEach((op, index) => {
    const root = find(elements[index]!)
    const group = groups.get(root) ?? []
    group.push(op as unknown as WireOperation)
    groups.set(root, group)
  })
  return [...groups.values()]
}

/** The bytes of a replay frame (the client sequence number counted with 10 digits, so the real frame is never larger). */
export function replayFrameBytes(baseSeq: number, groups: WireOperation[][]): number {
  return utf8Bytes(JSON.stringify({ type: 'replay', clientSeq: 1_000_000_000, baseSeq, groups: groups.map((ops) => ({ ops })) }))
}

export interface Packed {
  /** whole groups per message, in order */
  messages: WireOperation[][][]
  /** groups that alone exceed 500 operations or 262,144 bytes: they go to the list with the reason `limit` */
  limited: WireOperation[][]
}

/** Packs whole groups into messages of at most 500 operations, 500 groups and 262,144 bytes. */
export function packGroups(baseSeq: number, groups: WireOperation[][]): Packed {
  const messages: WireOperation[][][] = []
  const limited: WireOperation[][] = []
  let current: WireOperation[][] = []
  let operations = 0
  for (const group of groups) {
    if (group.length > MAX_REPLAY_OPERATIONS || replayFrameBytes(baseSeq, [group]) > MAX_REPLAY_BYTES) {
      limited.push(group)
      continue
    }
    const fits = operations + group.length <= MAX_REPLAY_OPERATIONS && current.length < MAX_REPLAY_OPERATIONS && replayFrameBytes(baseSeq, [...current, group]) <= MAX_REPLAY_BYTES
    if (!fits && current.length > 0) {
      messages.push(current)
      current = []
      operations = 0
    }
    current.push(group)
    operations += group.length
  }
  if (current.length > 0) messages.push(current)
  return { messages, limited }
}

/**
 * How long to wait before a message of `operations` operations may be sent, given the times (ms) of the messages sent: at most 20
 * messages and 500 operations within the window. 0 when it may go at once.
 */
export function paceDelay(sent: { at: number; operations: number }[], operations: number, now: number): number {
  const recent = sent.filter((entry) => now - entry.at < RATE_WINDOW_MS)
  let messages = recent.length
  let total = recent.reduce((sum, entry) => sum + entry.operations, 0)
  let wait = 0
  for (const entry of recent) {
    if (messages < RATE_MESSAGES && total + operations <= RATE_OPERATIONS) break
    wait = entry.at + RATE_WINDOW_MS - now
    messages--
    total -= entry.operations
  }
  return Math.max(0, wait)
}
