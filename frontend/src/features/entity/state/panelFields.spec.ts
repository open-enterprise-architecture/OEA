import { describe, expect, it } from 'vitest'
import type { Rejection } from '../../../shared/api/problem'
import { changedKeys, firstFieldWithMessage, messagesOf, patchOf } from './panelFields'

// spec platform/main-window "Edit in the properties panel": what a save sends and where a rejection is shown (US-174, design D1 and D6)

const A = 'a1000000-0000-4000-8000-0000000000c1'
const B = 'a1000000-0000-4000-8000-0000000000c2'
const texts = { forbidden: 'forbidden', completed: 'completed', tooLarge: 'large', failed: 'failed', blocked: (names: string) => `blocked ${names}` }
const rejection = (partial: Partial<Rejection>): Rejection => ({ status: 422, problemType: 'validation-failed', invalidFields: [], ...partial })

describe('changedKeys', () => {
  it('lists the fields that differ and treats a missing value as empty text', () => {
    expect(changedKeys({ name: 'a', [A]: '' }, { name: 'a', [A]: '' })).toEqual([])
    expect(changedKeys({ name: 'a' }, { name: 'b', [A]: 'x' }).sort()).toEqual(['name', A].sort())
    expect(changedKeys({ [A]: 'x' }, {})).toEqual([A])
  })
})

describe('patchOf', () => {
  const all = () => true
  it('sends only the changed fields the person may write, in the order of the properties', () => {
    const patch = patchOf({ name: 'a', description: 'd', [A]: '1', [B]: '2' }, { name: 'b', description: 'd', [A]: '1', [B]: '3' }, all, true)
    expect(patch?.body).toEqual({ name: 'b', properties: [{ propertyDefId: B, value: '3' }] })
    expect(patch?.sent).toEqual([{ propertyDefId: B }])
  })
  it('sends an emptied value as empty text', () => {
    expect(patchOf({ [A]: '1' }, { [A]: '' }, all, true)?.body).toEqual({ properties: [{ propertyDefId: A, value: '' }] })
  })
  it('leaves out a field that is no longer writable and returns nothing when nothing is left', () => {
    expect(patchOf({ [A]: '1' }, { [A]: '2' }, () => false, true)).toBeUndefined()
    expect(patchOf({ name: 'a' }, { name: 'b' }, all, false)).toBeUndefined()
    expect(patchOf({ name: 'a', [A]: '1' }, { name: 'b', [A]: '2' }, all, false)?.body).toEqual({ properties: [{ propertyDefId: A, value: '2' }] })
  })
  it('returns nothing for no difference', () => {
    expect(patchOf({ name: 'a' }, { name: 'a' }, all, true)).toBeUndefined()
  })
})

describe('messagesOf', () => {
  const sent = [{ propertyDefId: A }, { propertyDefId: B }]
  it('puts a message of properties[i] at the property sent at i, name and description at their fields, the rest above the buttons', () => {
    const messages = messagesOf(
      rejection({ errors: [{ field: 'properties[1]', message: 'bad B' }, { field: 'name', message: 'bad name' }, { field: 'description', message: 'bad text' }, { field: 'other', message: 'rest' }] }),
      sent,
      texts,
    )
    expect(messages).toEqual({ fields: { [B]: 'bad B', name: 'bad name', description: 'bad text' }, general: 'rest' })
  })
  it('keeps the first message of a field', () => {
    expect(messagesOf(rejection({ errors: [{ field: 'properties[0]', message: 'one' }, { field: 'properties[0]', message: 'two' }] }), sent, texts).fields[A]).toBe('one')
  })
  it('shows an index with no property sent above the buttons', () => {
    expect(messagesOf(rejection({ errors: [{ field: 'properties[5]', message: 'x' }] }), sent, texts)).toEqual({ fields: {}, general: 'x' })
  })
  it.each([
    [403, 'forbidden-type', 'forbidden'],
    [409, 'other', 'completed'],
    [413, 'x', 'large'],
    [500, 'x', 'failed'],
  ])('answers %s above the buttons', (status, problemType, text) => {
    expect(messagesOf(rejection({ status, problemType }), sent, texts)).toEqual({ fields: {}, general: text })
  })
  it('names the solutions that block the change', () => {
    const blocked = rejection({ status: 409, problemType: 'entity-blocked', entities: [{ entityId: 1, issues: [{ solutionName: 'S1' }, { solutionName: 'S2' }, { solutionName: 'S1' }] }] } as never)
    expect(messagesOf(blocked, sent, texts).general).toBe('blocked S1, S2')
  })
})

describe('firstFieldWithMessage', () => {
  it('finds the first field of the form that has a message', () => {
    expect(firstFieldWithMessage({ fields: { [B]: 'x', name: 'y' } }, ['name', 'description', A, B])).toBe('name')
    expect(firstFieldWithMessage({ fields: { [B]: 'x' } }, ['name', A, B])).toBe(B)
    expect(firstFieldWithMessage({ fields: {} }, ['name'])).toBeUndefined()
  })
})
