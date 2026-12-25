import { IDBFactory } from 'fake-indexeddb'
import { beforeEach, describe, expect, it } from 'vitest'
import { KURT, MICHAEL, OWNER, SOLUTION, world, type World } from '../../../test/solutionServer'
import type { KeptChange, NotAppliedReason } from './changes'
import { actionsOf, applyEntry } from './notApplied'
import { createSolutionOffline, type SolutionOffline } from './solutionOffline'
import { createSolutionStore } from './solutionStore'

// spec solution/solution-offline "Changes not applied in a solution" (US-169 AC3, AC4; design D5)

describe('the actions of an entry', () => {
  // the table of design D5: reason, action of the change, then the offered actions
  it.each([
    ['conflict', 'modify', ['apply', 'discard']],
    ['conflict', 'remove', ['apply', 'discard']],
    ['removed', 'modify', ['apply', 'discard']],
    ['removed', 'edit-proposal', ['apply', 'discard']],
    ['exists', 'propose', ['edit', 'discard']],
    ['exists', 'retire', ['discard']],
    ['rejected', 'propose', ['apply', 'edit', 'discard']],
    ['rejected', 'modify', ['apply', 'edit', 'discard']],
    ['rejected', 'retire', ['apply', 'discard']],
    ['completed', 'modify', ['discard']],
    ['completed', 'propose', ['discard']],
  ] as [NotAppliedReason, KeptChange['action'], string[]][])('%s of %s offers %j', (reason, action, offered) => {
    expect(actionsOf({ reason, action })).toEqual(offered)
  })
})

describe('apply', () => {
  let w: World
  let offline: SolutionOffline

  beforeEach(() => {
    w = world()
    const store = createSolutionStore({ idb: new IDBFactory() })
    offline = createSolutionOffline({ personId: MICHAEL.id, fetchFn: () => w.fetch as typeof fetch, store: () => store, channel: () => ({ postMessage: () => undefined, close: () => undefined, onmessage: null }) as never })
  })

  async function listed(change: Partial<KeptChange>): Promise<KeptChange> {
    await offline.keep(SOLUTION, { action: 'modify', entityId: 102, name: 'SAP ERP', base: {}, own: {} })
    const [entry] = offline.changesOf(SOLUTION)
    await offline.update(SOLUTION, entry!.id, (current) => ({ ...current, state: 'not-applied', reason: 'conflict', person: 'Kurt Keller', ...change }))
    return offline.changesOf(SOLUTION)[0]!
  }

  const apply = (entry: KeptChange) => applyEntry(offline, SOLUTION, entry, w.fetch as typeof fetch, MICHAEL.id)

  it('saves the own values over the current state: the delta holds the own description and the entry is gone', async () => {
    const delta = w.add({ type: 'modified', name: 'SAP ERP', entityId: 102, fields: { description: { before: 'Old', after: 'Kurt text', by: KURT } } })
    const entry = await listed({ deltaId: delta.id, base: { description: 'Kurt text' }, baseVersion: 1, own: { description: 'Mine' }, conflicts: [{ key: 'description', mine: 'Mine', theirs: 'Kurt text', person: 'Kurt Keller' }] })
    expect(await apply(entry)).toBe('applied')
    expect(delta.fields.description?.after).toBe('Mine')
    expect(offline.changesOf(SOLUTION)).toHaveLength(0)
  })

  it('captures anew when the delta was removed', async () => {
    const entry = await listed({ reason: 'removed', deltaId: 'ae000000-0000-4000-8000-0000000000ff', base: { name: 'SAP ERP' }, own: { name: 'SAP S/4' } })
    expect(await apply(entry)).toBe('applied')
    expect(Object.values(w.deltas)[0]).toMatchObject({ type: 'modified', entityId: 102 })
    expect(Object.values(w.deltas)[0]!.fields.name?.after).toBe('SAP S/4')
    expect(offline.changesOf(SOLUTION)).toHaveLength(0)
  })

  it('keeps the entry with the new reason when the server rejects the change again', async () => {
    const entry = await listed({ reason: 'rejected', own: { name: 'SAP S/4' }, base: { name: 'SAP ERP' } })
    w.force.push({ part: '/deltas', method: 'POST', status: 422, problem: 'validation-failed', errors: [{ field: 'name', message: 'Still too long.' }], times: 5 })
    expect(await apply(entry)).toBe('listed')
    expect(offline.changesOf(SOLUTION)[0]).toMatchObject({ state: 'not-applied', reason: 'rejected', message: 'Still too long.' })
  })

  it('keeps a value changed again since in the list with the new current value', async () => {
    const delta = w.add({ type: 'modified', name: 'SAP ERP', entityId: 102, fields: { description: { before: 'Old', after: 'Kurt text', by: KURT } } })
    const entry = await listed({ deltaId: delta.id, base: { description: 'Kurt text' }, baseVersion: 1, own: { description: 'Mine' } })
    w.kurtSets(delta.id, 'description', 'Kurt again')
    expect(await apply(entry)).toBe('listed')
    expect(offline.changesOf(SOLUTION)[0]).toMatchObject({ state: 'not-applied', reason: 'conflict', conflicts: [{ key: 'description', mine: 'Mine', theirs: 'Kurt again' }] })
    expect(delta.fields.description?.after).toBe('Kurt again')
  })

  it('becomes a kept change with the current values as its base without a connection', async () => {
    const delta = w.add({ type: 'modified', name: 'SAP ERP', entityId: 102, fields: { description: { before: 'Old', after: 'Kurt text', by: KURT } } })
    const entry = await listed({ deltaId: delta.id, base: { description: 'Kurt text' }, own: { description: 'Mine' } })
    w.down.push('/deltas')
    expect(await apply(entry)).toBe('kept')
    expect(offline.changesOf(SOLUTION)[0]).toMatchObject({ state: 'kept', base: { description: 'Kurt text' }, own: { description: 'Mine' } })
  })

  it('shows no current value of a property the person may not read', async () => {
    const entry = await listed({ own: { [OWNER]: 'Mine' }, conflicts: [{ key: OWNER, mine: 'Mine' }] })
    expect(entry.conflicts?.[0]).not.toHaveProperty('theirs')
  })
})
