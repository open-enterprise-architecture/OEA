import { describe, expect, it } from 'vitest'
import { APPLICATION, COST, KURT, MICHAEL, OWNER, SOLUTION, world, type World } from '../../../test/solutionServer'
import type { KeptChange } from './changes'
import { mergeChange, MERGE_ATTEMPTS, planFields, type MergeOutcome } from './mergeChange'

// spec solution/solution-offline "Merge of kept changes" and "Merge of retired, removed and proposed entities" (US-169 AC2, AC3, AC5; design D4)

const ERP = 102

function change(overrides: Partial<KeptChange>): KeptChange {
  return { id: 'c1', action: 'modify', name: 'SAP ERP', labels: {}, createdAt: 1, revision: 1, base: {}, own: {}, state: 'kept', ...overrides }
}

function merge(w: World, kept: KeptChange): Promise<MergeOutcome> {
  return mergeChange(kept, { solutionId: SOLUTION, personId: MICHAEL.id, fetchFn: w.fetch as typeof fetch })
}

/** A modification of "SAP ERP" that Michael captured and Kurt edited later. */
function captured(w: World, fields: Record<string, { before?: string; after: string }>) {
  return w.add({ type: 'modified', name: 'SAP ERP', entityId: ERP, fields: Object.fromEntries(Object.entries(fields).map(([key, f]) => [key, { ...f, by: KURT }])) })
}

describe('planFields', () => {
  const kurt = () => KURT
  const unknown = () => undefined
  const self = () => MICHAEL
  // base, own, theirs, editor of the field, expected send, expected conflict (mine, theirs, person)
  it.each([
    ['only the person changed it', { a: '1' }, { a: '2' }, { a: '1' }, kurt, { a: '2' }, undefined],
    ['only the other changed it', { a: '1' }, { a: '1' }, { a: '3' }, kurt, {}, undefined],
    ['both changed it to the same value', { a: '1' }, { a: '2' }, { a: '2' }, kurt, {}, undefined],
    ['both changed it to different values', { a: '1' }, { a: '2' }, { a: '3' }, kurt, {}, { mine: '2', theirs: '3', person: 'Kurt Keller' }],
    ['both changed it, the editor is the person on another device', { a: '1' }, { a: '2' }, { a: '3' }, self, { a: '2' }, undefined],
    ['both changed it, the editor is unknown', { a: '1' }, { a: '2' }, { a: '3' }, unknown, {}, { mine: '2', theirs: '3', person: undefined }],
    ['taken out of the delta by another', { a: '1' }, { a: '2' }, {}, kurt, {}, { mine: '2', theirs: undefined, person: 'Kurt Keller' }],
    ['added by the person, absent in the delta', {}, { a: '2' }, {}, kurt, { a: '2' }, undefined],
  ])('%s', (_name, base, own, theirs, editor, send, conflict) => {
    const plan = planFields(base, own, theirs, editor, MICHAEL.id)
    expect(plan.send).toEqual(send)
    if (conflict) expect(plan.conflicts).toEqual([{ key: 'a', ...conflict }])
    else expect(plan.conflicts).toEqual([])
  })

  it('never compares or sends a value the person may not read', () => {
    const plan = planFields({ [COST]: '5' }, { [COST]: '9' }, {}, kurt, MICHAEL.id, new Set([COST]))
    expect(plan.send).toEqual({})
    expect(plan.conflicts).toEqual([{ key: COST, mine: '9' }])
  })
})

describe('mergeChange of a modification', () => {
  it('saves the own name and keeps the description another person saved (different attributes)', async () => {
    const w = world()
    const delta = captured(w, { description: { before: 'Old', after: 'D1' } })
    w.kurtSets(delta.id, 'description', 'D2')
    const outcome = await merge(w, change({ deltaId: delta.id, baseVersion: 1, base: { description: 'D1' }, own: { description: 'D1', name: 'SAP S/4' } }))
    expect(outcome.kind).toBe('done')
    expect(delta.fields.name?.after).toBe('SAP S/4')
    expect(delta.fields.description?.after).toBe('D2')
    // only the own attribute was sent
    expect(w.bodies.at(-1)).toEqual({ name: 'SAP S/4', properties: [] })
  })

  it('saves the name and lists the description both changed, with both values and the person (same attribute)', async () => {
    const w = world()
    const delta = captured(w, { description: { before: 'Old', after: 'D1' } })
    w.kurtSets(delta.id, 'description', 'D2')
    const outcome = await merge(w, change({ deltaId: delta.id, base: { description: 'D1' }, own: { description: 'Mine', name: 'SAP S/4' } }))
    expect(outcome).toMatchObject({ kind: 'listed', reason: 'conflict', person: 'Kurt Keller', wrote: true, conflicts: [{ key: 'description', mine: 'Mine', theirs: 'D2', person: 'Kurt Keller' }] })
    expect(delta.fields.name?.after).toBe('SAP S/4')
    expect(delta.fields.description?.after).toBe('D2')
  })

  it('lists nothing when both changed the description to the same text', async () => {
    const w = world()
    const delta = captured(w, { description: { before: 'Old', after: 'D1' } })
    w.kurtSets(delta.id, 'description', 'Same')
    const outcome = await merge(w, change({ deltaId: delta.id, base: { description: 'D1' }, own: { description: 'Same' } }))
    expect(outcome.kind).toBe('done')
    expect(w.seen.filter((entry) => entry.startsWith('PUT'))).toEqual([])
  })

  it('applies the own value when the other value was saved by the person themselves on another device', async () => {
    const w = world()
    const delta = captured(w, { description: { before: 'Old', after: 'D1' } })
    w.kurtSets(delta.id, 'description', 'From the second device', MICHAEL)
    const outcome = await merge(w, change({ deltaId: delta.id, base: { description: 'D1' }, own: { description: 'First device' } }))
    expect(outcome.kind).toBe('done')
    expect(delta.fields.description?.after).toBe('First device')
  })

  it('lists a change of the repository before the first capture: no delta is captured, the current value is shown', async () => {
    const w = world()
    w.entity(ERP).description = 'Kurt changed it'
    const outcome = await merge(w, change({ base: { name: 'SAP ERP', description: 'Old' }, own: { description: 'Mine' }, entityId: ERP }))
    expect(outcome).toMatchObject({ kind: 'listed', reason: 'conflict', conflicts: [{ key: 'description', mine: 'Mine', theirs: 'Kurt changed it' }] })
    expect(outcome.kind === 'listed' && outcome.person).toBeUndefined()
    expect(w.seen.some((entry) => entry.startsWith('POST'))).toBe(false)
  })

  it('captures a modification without a delta when the baseline did not change', async () => {
    const w = world()
    const outcome = await merge(w, change({ base: { name: 'SAP ERP', description: 'Old' }, own: { name: 'SAP S/4' }, entityId: ERP }))
    expect(outcome).toMatchObject({ kind: 'done' })
    expect(Object.values(w.deltas)).toHaveLength(1)
    expect(Object.values(w.deltas)[0]!.fields.name).toMatchObject({ before: 'SAP ERP', after: 'SAP S/4' })
  })

  it('merges into the delta Kurt captured at the same moment (captured by both): one delta holds both', async () => {
    const w = world()
    const delta = captured(w, { description: { before: 'Old', after: 'Kurt description' } })
    const outcome = await merge(w, change({ base: { name: 'SAP ERP', description: 'Old' }, own: { name: 'SAP S/4' }, entityId: ERP }))
    expect(outcome.kind).toBe('done')
    expect(Object.values(w.deltas)).toHaveLength(1)
    expect(delta.fields.name?.after).toBe('SAP S/4')
    expect(delta.fields.description?.after).toBe('Kurt description')
  })

  // the panel reads every attribute, also those the delta does not hold: their base is the value of the baseline
  it.each([
    ['unchanged in the baseline: saved', 'Old', 'done'],
    ['changed in the baseline meanwhile: listed', 'Kurt changed it', 'listed'],
  ])('an attribute the existing delta does not hold, %s', async (_name, now, kind) => {
    const w = world()
    const delta = captured(w, { name: { before: 'SAP ERP', after: 'N1' } })
    w.entity(ERP).description = now
    const outcome = await merge(w, change({ entityId: ERP, deltaId: delta.id, base: { name: 'N1', description: 'Old' }, own: { description: 'Mine' } }))
    expect(outcome.kind).toBe(kind)
    expect(delta.fields.description?.after).toBe(kind === 'done' ? 'Mine' : undefined)
  })

  it('lists a change of the repository also when Kurt captured the delta at the same moment', async () => {
    const w = world()
    w.entity(ERP).description = 'Kurt changed it'
    const delta = captured(w, { [OWNER]: { before: 'IT', after: 'Sales' } })
    const outcome = await merge(w, change({ entityId: ERP, base: { name: 'SAP ERP', description: 'Old' }, own: { name: 'SAP S/4', description: 'Mine' } }))
    expect(outcome).toMatchObject({ kind: 'listed', reason: 'conflict', conflicts: [{ key: 'description', theirs: 'Kurt changed it' }] })
    expect(delta.fields.name?.after).toBe('SAP S/4')
    expect(delta.fields.description).toBeUndefined()
  })

  it('lists the whole change when another person removed the delta', async () => {
    const w = world()
    const outcome = await merge(w, change({ deltaId: 'ae000000-0000-4000-8000-0000000000ff', base: {}, own: { name: 'SAP S/4' } }))
    expect(outcome).toEqual({ kind: 'listed', reason: 'removed' })
    expect(w.seen.some((entry) => entry.startsWith('PUT') || entry.startsWith('POST'))).toBe(false)
  })

  it('never compares or sends a value the person may not read, and lists it without the current value', async () => {
    const w = world()
    const delta = captured(w, { name: { before: 'SAP ERP', after: 'SAP ERP 2' } })
    delta.fields[COST] = { before: '5', after: '6', by: KURT, redacted: true }
    delta.version++
    const outcome = await merge(w, change({ deltaId: delta.id, base: { name: 'SAP ERP 2', [COST]: '6' }, own: { name: 'SAP ERP 2', [COST]: '9' } }))
    expect(outcome).toMatchObject({ kind: 'listed', conflicts: [{ key: COST, mine: '9' }] })
    expect(JSON.stringify(outcome)).not.toContain('"theirs"')
    expect(w.seen.some((entry) => entry.startsWith('PUT'))).toBe(false)
  })

  // spec "Changed again during the merge": 412 repeats read, merge and send; after 3 attempts the change stays kept
  it.each([
    [0, 'done', 1],
    [1, 'done', 2],
    [MERGE_ATTEMPTS - 1, 'done', MERGE_ATTEMPTS],
    [MERGE_ATTEMPTS, 'again', MERGE_ATTEMPTS],
  ])('answers 412 %i times: %s after %i attempts', async (stale, kind, attempts) => {
    const w = world()
    const delta = captured(w, { description: { before: 'Old', after: 'D1' } })
    w.stale = stale
    const outcome = await merge(w, change({ deltaId: delta.id, base: { description: 'D1' }, own: { description: 'D1', name: 'SAP S/4' } }))
    expect(outcome.kind).toBe(kind)
    expect(w.seen.filter((entry) => entry.startsWith('PUT'))).toHaveLength(attempts)
  })
})

describe('mergeChange of a proposal, a retirement and a removal', () => {
  const proposal = (overrides: Partial<KeptChange> = {}) => change({ action: 'propose', name: 'Salesforce', metatypeId: APPLICATION, own: { name: 'Salesforce', description: 'CRM', [OWNER]: 'Sales' }, ...overrides })

  it('sends a proposal', async () => {
    const w = world()
    expect((await merge(w, proposal())).kind).toBe('done')
    expect(Object.values(w.deltas).map((d) => d.fields.name?.after)).toEqual(['Salesforce'])
  })

  it('counts a proposal whose answer was lost as applied: the delta holds the own values', async () => {
    const w = world()
    w.add({ type: 'new', name: 'Salesforce', createdBy: MICHAEL, fields: { name: { after: 'Salesforce', by: MICHAEL }, description: { after: 'CRM', by: MICHAEL }, [OWNER]: { after: 'Sales', by: MICHAEL } } })
    expect((await merge(w, proposal())).kind).toBe('done')
    expect(Object.values(w.deltas)).toHaveLength(1)
  })

  it('lists a proposal whose name another person proposed with other values, naming the person', async () => {
    const w = world()
    w.add({ type: 'new', name: 'Salesforce', createdBy: KURT, fields: { name: { after: 'Salesforce', by: KURT }, description: { after: 'Other', by: KURT } } })
    expect(await merge(w, proposal())).toMatchObject({ kind: 'listed', reason: 'exists', person: 'Kurt Keller' })
    expect(Object.values(w.deltas)).toHaveLength(1)
  })

  it('lists a proposal with the same values that another person captured', async () => {
    const w = world()
    w.add({ type: 'new', name: 'Salesforce', createdBy: KURT, fields: { name: { after: 'Salesforce', by: KURT }, description: { after: 'CRM', by: KURT }, [OWNER]: { after: 'Sales', by: KURT } } })
    expect(await merge(w, proposal())).toMatchObject({ kind: 'listed', reason: 'exists' })
  })

  it('retires an entity, and counts a retirement that exists already as done', async () => {
    const w = world()
    const retire = change({ action: 'retire', entityId: 104, name: 'CRM-Legacy' })
    expect((await merge(w, retire)).kind).toBe('done')
    // again: the delta `retiring` exists (an answer lost, or another person retired it)
    expect((await merge(w, retire)).kind).toBe('done')
    expect(Object.values(w.deltas)).toHaveLength(1)
  })

  it('lists a retirement of an entity that has another delta', async () => {
    const w = world()
    captured(w, { name: { before: 'SAP ERP', after: 'X' } })
    expect(await merge(w, change({ action: 'retire', entityId: ERP }))).toMatchObject({ kind: 'listed', reason: 'exists', person: 'Kurt Keller' })
  })

  it('removes a delta nobody edited, and counts one that is gone as done', async () => {
    const w = world()
    const billing = w.add({ type: 'modified', name: 'Billing', entityId: 103, fields: { name: { before: 'Billing', after: 'Billing 2', by: MICHAEL } } })
    expect((await merge(w, change({ action: 'remove', deltaId: billing.id, baseVersion: 1, base: { name: 'Billing 2' } }))).kind).toBe('done')
    expect(w.deltas[billing.id]).toBeUndefined()
    expect((await merge(w, change({ action: 'remove', deltaId: billing.id, baseVersion: 1, base: { name: 'Billing 2' } }))).kind).toBe('done')
  })

  it('does not remove a delta another person edited since, and names the person', async () => {
    const w = world()
    const portal = w.add({ type: 'modified', name: 'Portal', entityId: 103, fields: { name: { before: 'Portal', after: 'Portal 2', by: MICHAEL } } })
    w.kurtSets(portal.id, 'description', 'Edited by Kurt')
    const outcome = await merge(w, change({ action: 'remove', deltaId: portal.id, baseVersion: 1, base: { name: 'Portal 2' } }))
    expect(outcome).toMatchObject({ kind: 'listed', reason: 'conflict', person: 'Kurt Keller' })
    expect(w.deltas[portal.id]).toBeDefined()
  })

  it('removes a delta whose only newer edits are the own ones', async () => {
    const w = world()
    const delta = w.add({ type: 'modified', name: 'Portal', entityId: 103, fields: { name: { before: 'Portal', after: 'Portal 2', by: MICHAEL } } })
    w.kurtSets(delta.id, 'description', 'Own edit on another device', MICHAEL)
    expect((await merge(w, change({ action: 'remove', deltaId: delta.id, baseVersion: 1, base: { name: 'Portal 2' } }))).kind).toBe('done')
    expect(w.deltas[delta.id]).toBeUndefined()
  })
})

describe('mergeChange answers of the server', () => {
  const propose = change({ action: 'propose', name: 'X', metatypeId: APPLICATION, own: { name: 'X' } })

  it.each([
    [{ status: 422, problem: 'validation-failed', errors: [{ field: 'name', message: 'Too long.' }] }, { kind: 'listed', reason: 'rejected', message: 'Too long.' }],
    [{ status: 409, problem: 'entity-blocked' }, { kind: 'listed', reason: 'rejected' }],
    [{ status: 409, problem: 'solution-completed' }, { kind: 'completed' }],
    [{ status: 403, problem: 'forbidden' }, { kind: 'forbidden' }],
    [{ status: 429, problem: 'too-many-requests' }, { kind: 'wait', seconds: 60 }],
    [{ status: 502 }, { kind: 'offline', status: 502 }],
    [{ status: 503 }, { kind: 'offline', status: 503 }],
    [{ status: 504 }, { kind: 'offline', status: 504 }],
    [{ status: 401, problem: 'unauthorized' }, { kind: 'offline', status: 401 }],
    [{ status: 503, problem: 'unavailable' }, { kind: 'again' }],
    [{ status: 500, problem: 'internal' }, { kind: 'again' }],
  ])('%j gives %j', async (answer, expected) => {
    const w = world()
    w.force.push({ part: '/deltas', method: 'POST', ...answer })
    expect(await merge(w, propose)).toMatchObject(expected)
  })

  it('throws a lost connection on', async () => {
    const w = world()
    w.down.push('/deltas')
    await expect(merge(w, propose)).rejects.toBeInstanceOf(TypeError)
  })
})
