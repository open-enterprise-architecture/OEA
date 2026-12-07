import { describe, expect, it } from 'vitest'
import {
  addNConnection,
  clickChip,
  dropAddedNConnection,
  keepNConnection,
  N_CONNECTION_LIMIT,
  nConnectionRequest,
  nConnectionsEdited,
  NO_N_EDITS,
  pruneNConnections,
  removeNConnection,
  shownCount,
  type AddedNConnection,
} from './nConnections'

const ADDED: Omit<AddedNConnection, 'key'> = { edgeConnectionId: 7, metatypeId: 'aaaaaaaa-0000-4000-8000-000000000001', metatypeName: 'Carries Data', targetId: 42, targetName: 'Order Item', targetMetatypeName: 'Data Object' }

describe('the chips of the panel', () => {
  const all = ['carries', 'security']

  it('keeps only the clicked chip while all are active', () => {
    expect([...clickChip(new Set(all), all, 'security')]).toEqual(['security'])
  })

  it('toggles a chip while not all are active', () => {
    expect([...clickChip(new Set(['security']), all, 'carries')].sort()).toEqual(['carries', 'security'])
    expect([...clickChip(new Set(['carries', 'security']), all, 'security')]).toEqual(['security'])
  })

  it('activates all again when the last active chip is turned off', () => {
    expect([...clickChip(new Set(['security']), all, 'security')].sort()).toEqual(['carries', 'security'])
  })

  it('keeps the only chip of a single-type edge active', () => {
    expect([...clickChip(new Set(['carries']), ['carries'], 'carries')]).toEqual(['carries'])
  })
})

describe('the unsaved changes of the n-connections', () => {
  it('counts the added and removed connections of an edge', () => {
    let edits = addNConnection(NO_N_EDITS, ADDED)!
    edits = addNConnection(edits, ADDED)!
    edits = removeNConnection(edits, { connectionId: 103, version: 3, edgeConnectionId: 7, name: 'Carries Data #103' })!
    expect(shownCount(edits, 7, 3)).toBe(4)
    expect(shownCount(edits, 8, 3)).toBe(3)
    expect(shownCount(edits, undefined, 0)).toBe(0)
    expect(nConnectionsEdited(edits)).toBe(true)
    expect(nConnectionsEdited(NO_N_EDITS)).toBe(false)
  })

  it('sends the added connection from the edge connection and the removed one with its version', () => {
    let edits = addNConnection(NO_N_EDITS, ADDED)!
    edits = removeNConnection(edits, { connectionId: 103, version: 3, edgeConnectionId: 7, name: 'x' })!
    const request = nConnectionRequest(edits, new Set([7]))
    expect(request.newConnections).toEqual([{ key: edits.added[0]!.key, metatypeId: ADDED.metatypeId, sourceEdgeConnectionId: 7, targetEntityId: 42 }])
    expect(request.removedConnections).toEqual([{ connectionId: 103, expectedVersion: 3 }])
    expect(nConnectionRequest(edits, new Set([9]))).toEqual({ newConnections: [], removedConnections: [] })
    expect(pruneNConnections(edits, new Set([9]))).toEqual(NO_N_EDITS)
    expect(pruneNConnections(edits, new Set([7]))).toBe(edits)
  })

  it('takes a change back', () => {
    let edits = addNConnection(NO_N_EDITS, ADDED)!
    edits = removeNConnection(edits, { connectionId: 103, version: 3, edgeConnectionId: 7, name: 'x' })!
    expect(dropAddedNConnection(edits, edits.added[0]!.key).added).toEqual([])
    expect(keepNConnection(edits, 103).removed).toEqual([])
    // removing the same connection twice stays one removal
    expect(removeNConnection(edits, { connectionId: 103, version: 3, edgeConnectionId: 7, name: 'x' })!.removed).toHaveLength(1)
  })

  it.each([
    [N_CONNECTION_LIMIT - 1, true],
    [N_CONNECTION_LIMIT, false],
  ])('adds the next connection after %i added ones: %s', (count, accepted) => {
    let edits = NO_N_EDITS
    for (let index = 0; index < count; index++) edits = addNConnection(edits, ADDED)!
    expect(addNConnection(edits, ADDED) !== undefined).toBe(accepted)
  })

  it.each([
    [N_CONNECTION_LIMIT - 1, true],
    [N_CONNECTION_LIMIT, false],
  ])('removes the next connection after %i removed ones: %s', (count, accepted) => {
    let edits = NO_N_EDITS
    for (let index = 1; index <= count; index++) edits = removeNConnection(edits, { connectionId: index, version: 1, edgeConnectionId: 7, name: 'n' })!
    expect(removeNConnection(edits, { connectionId: count + 1, version: 1, edgeConnectionId: 7, name: 'n' }) !== undefined).toBe(accepted)
  })
})
