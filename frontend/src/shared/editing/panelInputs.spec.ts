import { afterEach, describe, expect, it, vi } from 'vitest'
import { knownPrincipal } from '../state/principal'
import { differs, draftOf, dropDraft, hasDraft, keepDraft } from './panelInputs'

// spec platform/main-window "Edit in the properties panel" AC6 (US-174, design D7): the unsaved inputs of the panel

afterEach(() => {
  dropDraft()
  knownPrincipal.key = undefined
})

describe('differs', () => {
  it('compares by field and treats a missing value as empty text', () => {
    expect(differs({ a: '' }, {})).toBe(false)
    expect(differs({ a: '1' }, { a: '1' })).toBe(false)
    expect(differs({ a: '1' }, { a: '2' })).toBe(true)
    expect(differs({}, { b: 'x' })).toBe(true)
  })
})

describe('drafts', () => {
  it('keeps the inputs for the subject and the person who typed them', () => {
    knownPrincipal.key = 'user:1'
    keepDraft({ key: 'entity:1', name: 'E', base: { a: '1' }, own: { a: '2' } })
    expect(draftOf('entity:1')?.own).toEqual({ a: '2' })
    expect(draftOf('entity:2')).toBeUndefined()
    knownPrincipal.key = 'user:2'
    expect(draftOf('entity:1')).toBeUndefined()
  })

  it('keeps nothing where no field differs and forgets an earlier draft of that subject', () => {
    knownPrincipal.key = 'user:1'
    keepDraft({ key: 'entity:1', name: 'E', base: { a: '1' }, own: { a: '2' } })
    keepDraft({ key: 'entity:1', name: 'E', base: { a: '2' }, own: { a: '2' } })
    expect(hasDraft()).toBe(false)
    expect(draftOf('entity:1')).toBeUndefined()
  })

  it('drops the draft of one subject only and all of them without a key', () => {
    knownPrincipal.key = 'user:1'
    keepDraft({ key: 'entity:1', name: 'E', base: {}, own: { a: 'x' } })
    dropDraft('entity:2')
    expect(hasDraft()).toBe(true)
    dropDraft('entity:1')
    expect(hasDraft()).toBe(false)
  })

  it('asks before the page is left exactly while inputs exist', () => {
    const add = vi.spyOn(window, 'addEventListener')
    const remove = vi.spyOn(window, 'removeEventListener')
    keepDraft({ key: 'entity:1', name: 'E', base: {}, own: { a: 'x' } })
    expect(add).toHaveBeenCalledWith('beforeunload', expect.any(Function))
    dropDraft()
    expect(remove).toHaveBeenCalledWith('beforeunload', expect.any(Function))
    add.mockRestore()
    remove.mockRestore()
  })
})
