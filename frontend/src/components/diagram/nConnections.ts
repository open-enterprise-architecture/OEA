import type { DiagramNConnectionCount, DiagramNewConnection, DiagramRemovedConnection } from '../../api/diagramView'

// The n-connections of an edge (ADR-010, US-066, US-067; design D4 of us-066-lineage-view): the connections that start at
// the connection of an edge. They are added and removed with the save of the diagram, as connections without an edge
// whose source is the connection of the edge (`sourceEdgeConnectionId`) and as `removedConnections`.

/** The most new connections and the most removed connections of one save. */
export const N_CONNECTION_LIMIT = 500

/** A connection to create with the next save. */
export interface AddedNConnection {
  key: string
  /** the connection of the edge, the source */
  edgeConnectionId: number
  metatypeId: string
  metatypeName: string
  targetId: number
  targetName: string
  targetMetatypeName: string
}

/** A connection to remove with the next save, with the version the panel read. */
export interface RemovedNConnection {
  connectionId: number
  version: number
  edgeConnectionId: number
  name: string
}

/** The unsaved changes of the n-connections of the diagram. */
export interface NConnectionEdits {
  added: AddedNConnection[]
  removed: RemovedNConnection[]
}

export const NO_N_EDITS: NConnectionEdits = { added: [], removed: [] }

export function nConnectionsEdited(edits: NConnectionEdits): boolean {
  return edits.added.length > 0 || edits.removed.length > 0
}

/** Adds a connection; `undefined` when the limit of 500 is reached. */
export function addNConnection(edits: NConnectionEdits, added: Omit<AddedNConnection, 'key'>): NConnectionEdits | undefined {
  if (edits.added.length >= N_CONNECTION_LIMIT) return undefined
  return { ...edits, added: [...edits.added, { ...added, key: crypto.randomUUID() }] }
}

/** Removes a connection that is saved, or drops one that was added with this save; `undefined` when the limit of 500 is reached. */
export function removeNConnection(edits: NConnectionEdits, removed: RemovedNConnection): NConnectionEdits | undefined {
  if (edits.removed.some((entry) => entry.connectionId === removed.connectionId)) return edits
  if (edits.removed.length >= N_CONNECTION_LIMIT) return undefined
  return { ...edits, removed: [...edits.removed, removed] }
}

/** Takes an added connection back. */
export function dropAddedNConnection(edits: NConnectionEdits, key: string): NConnectionEdits {
  return { ...edits, added: edits.added.filter((entry) => entry.key !== key) }
}

/** Takes the removal of a saved connection back. */
export function keepNConnection(edits: NConnectionEdits, connectionId: number): NConnectionEdits {
  return { ...edits, removed: edits.removed.filter((entry) => entry.connectionId !== connectionId) }
}

/** The count of an edge as it will be after the save: the saved count with the added and without the removed. */
export function shownCount(edits: NConnectionEdits, edgeConnectionId: number | undefined, saved: number): number {
  if (edgeConnectionId === undefined) return saved
  return (
    saved +
    edits.added.filter((entry) => entry.edgeConnectionId === edgeConnectionId).length -
    edits.removed.filter((entry) => entry.edgeConnectionId === edgeConnectionId).length
  )
}

/** The changes of the edges that stay in the layout, as the save sends them. */
export function nConnectionRequest(
  edits: NConnectionEdits,
  edgeConnections: Set<number>,
): { newConnections: DiagramNewConnection[]; removedConnections: DiagramRemovedConnection[] } {
  return {
    newConnections: edits.added
      .filter((entry) => edgeConnections.has(entry.edgeConnectionId))
      .map((entry) => ({ key: entry.key, metatypeId: entry.metatypeId, sourceEdgeConnectionId: entry.edgeConnectionId, targetEntityId: entry.targetId })),
    removedConnections: edits.removed
      .filter((entry) => edgeConnections.has(entry.edgeConnectionId))
      .map((entry) => ({ connectionId: entry.connectionId, expectedVersion: entry.version })),
  }
}

/** The changes without those of edges that left the layout. */
export function pruneNConnections(edits: NConnectionEdits, edgeConnections: Set<number>): NConnectionEdits {
  const added = edits.added.filter((entry) => edgeConnections.has(entry.edgeConnectionId))
  const removed = edits.removed.filter((entry) => edgeConnections.has(entry.edgeConnectionId))
  return added.length === edits.added.length && removed.length === edits.removed.length ? edits : { added, removed }
}

/**
 * The chips of the panel after a click: while all are active a click keeps only that one; otherwise it toggles the chip,
 * and turning off the last active chip makes all active again (US-067 AC3, AC4, REQ-063).
 */
export function clickChip(active: ReadonlySet<string>, all: readonly string[], clicked: string): Set<string> {
  if (active.size === all.length) return new Set([clicked])
  const next = new Set(active)
  if (next.has(clicked)) next.delete(clicked)
  else next.add(clicked)
  return next.size === 0 ? new Set(all) : next
}

/** The chips of the counts: one per connection metatype. */
export function chipsOf(counts: readonly DiagramNConnectionCount[]): string[] {
  return counts.map((count) => count.metatypeId)
}
