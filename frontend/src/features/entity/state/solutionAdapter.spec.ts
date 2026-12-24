import { describe, expect, it } from 'vitest'
import type { SolutionDelta, SolutionDeltaChange } from '../../solution/api/solutions'
import { captureUpdate, deltaFields, modifiedUpdate, proposedUpdate } from './solutionAdapter'

// spec solution/solution-entity-editing (US-174 AC2, design D4): what a save sends to the delta of a solution

const A = 'a1000000-0000-4000-8000-0000000000c1'
const B = 'a1000000-0000-4000-8000-0000000000c2'
const change = (partial: Partial<SolutionDeltaChange>): SolutionDeltaChange =>
  ({ field: 'property', propertyDefId: A, propertyName: 'A', dataType: 'string', redacted: false, before: { valueText: 'old' }, after: { valueText: 'new' }, lastEditedBy: null, ...partial }) as SolutionDeltaChange
const delta = (changes: SolutionDeltaChange[]) => ({ id: 'd', version: 3, deltaType: 'modified', changes, properties: [], name: 'N', description: null }) as unknown as SolutionDelta
const all = () => true

describe('deltaFields', () => {
  it('lists the written values of the changes and never a redacted one', () => {
    const fields = deltaFields(delta([change({}), change({ propertyDefId: B, redacted: true, after: null }), change({ field: 'name', propertyDefId: null, before: { valueText: 'x' }, after: { valueText: 'Renamed' } })]))
    expect(fields).toEqual({ [A]: 'new', name: 'Renamed' })
  })
})

describe('modifiedUpdate', () => {
  it('lays the changed field over the changes of the delta and keeps those', () => {
    const { update, sent } = modifiedUpdate(delta([change({})]), { [A]: 'new', [B]: '1' }, { [A]: 'new', [B]: '2' }, all, true)
    expect(update.properties).toEqual([{ propertyDefId: A, value: 'new' }, { propertyDefId: B, value: '2' }])
    expect(sent.map((entry) => entry.propertyDefId)).toEqual([A, B])
  })
  it('drops a field that is set back to the value recorded before', () => {
    const { update } = modifiedUpdate(delta([change({})]), { [A]: 'new' }, { [A]: 'old' }, all, true)
    expect(update.properties).toEqual([])
  })
  it('leaves out a redacted change and a change that is not writable, and sends no guess', () => {
    const fresh = delta([change({}), change({ propertyDefId: B, redacted: true, before: null, after: null })])
    const { update } = modifiedUpdate(fresh, {}, { [A]: 'x' }, (id) => id === A, true)
    expect(update.properties).toEqual([{ propertyDefId: A, value: 'x' }])
    const none = modifiedUpdate(fresh, { [B]: '1' }, { [B]: '2' }, () => false, true)
    expect(none.update.properties).toEqual([])
  })
  it('leaves out name and description where the name is not writable', () => {
    const { update } = modifiedUpdate(delta([]), { name: 'a' }, { name: 'b' }, all, false)
    expect(update.name).toBeUndefined()
  })
})

describe('captureUpdate', () => {
  it('sends the changed fields only', () => {
    const { update } = captureUpdate({ name: 'a', [A]: '1' }, { name: 'b', [A]: '1' }, all, true)
    expect(update).toEqual({ name: 'b', properties: [] })
  })
})

describe('proposedUpdate', () => {
  it('sends the delta new complete, the changed field laid over and no empty value', () => {
    const fresh = { ...delta([]), deltaType: 'new', name: 'Proposed', description: 'text', properties: [{ propertyDefId: A, redacted: false, valueText: 'one' }, { propertyDefId: B, redacted: true }] } as unknown as SolutionDelta
    const { update } = proposedUpdate(fresh, { [A]: 'one' }, { [A]: '' , name: 'Proposed'}, all, true)
    expect(update.name).toBe('Proposed')
    expect(update.description).toBe('text')
    expect(update.properties).toEqual([])
  })
  it('never sends a value the caller may not read', () => {
    const fresh = { ...delta([]), deltaType: 'new', name: 'P', properties: [{ propertyDefId: B, redacted: true }] } as unknown as SolutionDelta
    expect(proposedUpdate(fresh, {}, { [A]: 'x' }, all, true).update.properties).toEqual([{ propertyDefId: A, value: 'x' }])
  })
})
