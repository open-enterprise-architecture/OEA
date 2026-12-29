import { describe, expect, it } from 'vitest'
import type { MetamodelFileEntry } from '../api/metamodel'
import { blockedBy, byKey, choose, keepChoice, preselection, remove, required } from './fileChoice'

// spec metamodel/metamodel-file-import "Import on the metamodel screen": "Choosing an entry SHALL choose what it needs" (D10)

function entry(key: string, status: MetamodelFileEntry['status'], requires: string[] = [], selected = status === 'new'): MetamodelFileEntry {
  return {
    key,
    kind: key.startsWith('property') ? 'propertyDefinition' : 'metatype',
    id: null,
    name: key,
    status,
    reason: status === 'blocked' ? 'invalid' : null,
    message: null,
    changedFields: [],
    requires,
    selected,
    version: null,
    installedVersion: null,
    losses: null,
  }
}

const TYPE = entry('metatype:a', 'new', ['property:p'])
const PROPERTY = entry('property:p', 'new')
const LIST = [TYPE, PROPERTY, entry('metatype:b', 'new', ['metatype:c']), entry('metatype:c', 'new', ['metatype:b'])]

describe('fileChoice', () => {
  it('chooses what an entry needs and names it', () => {
    const change = choose(byKey(LIST), new Set(), 'metatype:a')
    expect([...change.chosen].sort()).toEqual(['metatype:a', 'property:p'])
    expect(change.also).toEqual(['property:p'])
  })

  it('names nothing when the needs are chosen already', () => {
    const change = choose(byKey(LIST), new Set(['property:p']), 'metatype:a')
    expect(change.also).toEqual([])
  })

  it('removes an entry and what needs it, and names it', () => {
    const change = remove(byKey(LIST), new Set(['metatype:a', 'property:p']), 'property:p')
    expect([...change.chosen]).toEqual([])
    expect(change.also).toEqual(['metatype:a'])
  })

  it('keeps the entries that do not need the removed one', () => {
    const change = remove(byKey(LIST), new Set(['metatype:a', 'property:p', 'metatype:b', 'metatype:c']), 'property:p')
    expect([...change.chosen].sort()).toEqual(['metatype:b', 'metatype:c'])
  })

  it('handles entries that need each other', () => {
    const chosen = choose(byKey(LIST), new Set(), 'metatype:b')
    expect([...chosen.chosen].sort()).toEqual(['metatype:b', 'metatype:c'])
    expect(remove(byKey(LIST), chosen.chosen, 'metatype:c').chosen.size).toBe(0)
  })

  it('ignores a needed entry that is unchanged or not in the list', () => {
    const list = [entry('metatype:a', 'new', ['metatype:u', 'metatype:gone']), entry('metatype:u', 'unchanged')]
    expect(required(byKey(list), 'metatype:a')).toEqual([])
  })

  it('finds the blocked entry an entry needs, also through another entry', () => {
    const list = [entry('metatype:a', 'new', ['metatype:b']), entry('metatype:b', 'new', ['metatype:x']), entry('metatype:x', 'blocked')]
    expect(blockedBy(byKey(list), 'metatype:a')?.key).toBe('metatype:x')
    expect(blockedBy(byKey(LIST), 'metatype:a')).toBeUndefined()
  })

  it('preselects the entries the server preselects with what they need, not the blocked ones', () => {
    const list = [entry('metatype:a', 'new', ['property:p']), entry('property:p', 'new', [], false), entry('metatype:z', 'blocked', [], true)]
    expect([...preselection(list)].sort()).toEqual(['metatype:a', 'property:p'])
  })

  it('keeps the choice that is still possible after a new preview', () => {
    const next = [entry('metatype:a', 'new'), entry('metatype:b', 'unchanged'), entry('metatype:c', 'blocked')]
    const kept = keepChoice(byKey(next), new Set(['metatype:a', 'metatype:b', 'metatype:c', 'metatype:gone']))
    expect([...kept]).toEqual(['metatype:a'])
  })
})
